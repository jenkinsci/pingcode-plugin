package io.jenkins.plugins.worktile.stage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import org.jenkinsci.plugins.pipeline.modeldefinition.actions.ExecutionModelAction;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStage;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStages;
import org.jenkinsci.plugins.workflow.actions.TagsAction;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graphanalysis.DepthFirstScanner;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.pipelinegraphanalysis.GenericStatus;
import org.jenkinsci.plugins.workflow.pipelinegraphanalysis.StageStatus;
import org.jenkinsci.plugins.workflow.pipelinegraphanalysis.StatusAndTiming;
import org.jenkinsci.plugins.workflow.support.steps.input.InputAction;
import org.jenkinsci.plugins.workflow.support.steps.input.InputStepExecution;

/** Maps a FlowNode onto the enclosing static top-level stage of this run revision. */
public final class StageStatusResolver {
    private StageStatusResolver() {}

    public static Optional<StageObservation> observe(WorkflowRun run, FlowNode node) {
        if (run == null || node == null) {
            return Optional.empty();
        }
        Set<String> topLevel = topLevelStageNames(run);
        if (topLevel.isEmpty()) {
            return Optional.empty();
        }
        if (isNestedStageBody(node, topLevel)) {
            return Optional.empty();
        }
        FlowNode start = enclosingTopLevelStage(node, topLevel);
        if (start == null) {
            return Optional.empty();
        }
        GenericStatus status = resolveStatus(run, start);
        if (status == null) {
            return Optional.empty();
        }
        return Optional.of(new StageObservation(start.getId(), start.getDisplayName(), status));
    }

    static Set<String> topLevelStageNames(WorkflowRun run) {
        ExecutionModelAction model = run.getAction(ExecutionModelAction.class);
        if (model == null) {
            return Collections.emptySet();
        }
        Set<String> names = new LinkedHashSet<String>();
        addStages(names, model.getStages());
        return names;
    }

    static List<FlowNode> topLevelStageStarts(WorkflowRun run) {
        Set<String> names = topLevelStageNames(run);
        if (names.isEmpty() || run.getExecution() == null) {
            return Collections.emptyList();
        }
        List<FlowNode> starts = new ArrayList<FlowNode>();
        for (FlowNode node : new DepthFirstScanner().allNodes(run.getExecution())) {
            if (isTopLevelStageStart(node, names)) {
                starts.add(node);
            }
        }
        return starts;
    }

    private static void addStages(Set<String> names, ModelASTStages stages) {
        if (stages == null || stages.getStages() == null) {
            return;
        }
        for (ModelASTStage stage : stages.getStages()) {
            if (stage != null && stage.getName() != null && !stage.getName().isEmpty()) {
                names.add(stage.getName());
            }
        }
    }

    private static FlowNode enclosingTopLevelStage(FlowNode node, Set<String> topLevel) {
        if (isTopLevelStageStart(node, topLevel)) {
            return node;
        }
        for (BlockStartNode block : node.iterateEnclosingBlocks()) {
            if (isTopLevelStageStart(block, topLevel)) {
                return block;
            }
        }
        return null;
    }

    private static boolean isTopLevelStageStart(FlowNode node, Set<String> topLevel) {
        if (!(node instanceof BlockStartNode) || node.getDisplayName() == null || !topLevel.contains(node.getDisplayName())) {
            return false;
        }
        for (BlockStartNode block : node.iterateEnclosingBlocks()) {
            if (block.getDisplayName() != null && topLevel.contains(block.getDisplayName())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNestedStageBody(FlowNode node, Set<String> topLevel) {
        if (!(node instanceof BlockStartNode) || isTopLevelStageStart(node, topLevel)) {
            return false;
        }
        String function = node.getDisplayFunctionName();
        return function != null && function.startsWith("{ (") && function.endsWith(")");
    }

    static String stageName(FlowNode node) {
        return node == null ? null : node.getDisplayName();
    }

    private static GenericStatus resolveStatus(WorkflowRun run, FlowNode start) {
        if (skipped(start)) {
            return GenericStatus.NOT_EXECUTED;
        }
        FlowNode end = start instanceof BlockStartNode ? ((BlockStartNode) start).getEndNode() : null;
        GenericStatus chunk = chunkStatus(run, start, end);
        boolean runningBranch = hasRunningWork(run, start, true);
        boolean paused = pausedInStage(run, start);
        boolean queued = chunk == GenericStatus.QUEUED || hasQueuedPlaceholder(run, start);
        if (end == null) {
            if (runningBranch) {
                return GenericStatus.IN_PROGRESS;
            }
            if (paused) {
                return GenericStatus.PAUSED_PENDING_INPUT;
            }
            if (queued) {
                return GenericStatus.QUEUED;
            }
            return chunk != null ? chunk : GenericStatus.IN_PROGRESS;
        }
        if (chunk == GenericStatus.PAUSED_PENDING_INPUT && runningBranch) {
            return GenericStatus.IN_PROGRESS;
        }
        if (chunk != null) {
            return chunk;
        }
        return GenericStatus.SUCCESS;
    }

    private static GenericStatus chunkStatus(WorkflowRun run, FlowNode start, FlowNode end) {
        try {
            FlowNode last = end != null ? end : latestNodeInStage(run, start);
            FlowNode before = firstParent(start);
            FlowNode after = end != null ? firstChildOutside(end, start) : null;
            return StatusAndTiming.computeChunkStatus2(run, start, last, before, after);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static boolean skipped(FlowNode start) {
        String tag = TagsAction.getTagValue(start, StageStatus.TAG_NAME);
        return StageStatus.getSkippedForConditional() != null
                && StageStatus.getSkippedForConditional().equals(tag);
    }

    private static boolean hasRunningWork(WorkflowRun run, FlowNode start, boolean ignorePausedInput) {
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return false;
        }
        Set<String> pausedNodes = ignorePausedInput ? pausedNodeIds(run) : Collections.<String>emptySet();
        for (FlowNode head : execution.getCurrentHeads()) {
            if (!belongsToStage(head, start)) {
                continue;
            }
            if (pausedNodes.contains(head.getId()) || isResourceWait(head)) {
                continue;
            }
            if (head.isRunning() || head.isActive()) {
                return true;
            }
        }
        return false;
    }

    private static boolean pausedInStage(WorkflowRun run, FlowNode start) {
        for (String nodeId : pausedNodeIds(run)) {
            FlowNode node = node(run, nodeId);
            if (node != null && belongsToStage(node, start)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> pausedNodeIds(WorkflowRun run) {
        InputAction action = run.getAction(InputAction.class);
        if (action == null) {
            return Collections.emptySet();
        }
        Set<String> ids = new LinkedHashSet<String>();
        try {
            for (InputStepExecution execution : action.getExecutions()) {
                if (execution == null || execution.isSettled()) {
                    continue;
                }
                FlowNode node = execution.getContext().get(FlowNode.class);
                if (node != null) {
                    ids.add(node.getId());
                } else if (execution.getId() != null) {
                    ids.add(execution.getId());
                }
            }
        } catch (IOException ignored) {
            return ids;
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return ids;
        } catch (TimeoutException ignored) {
            return ids;
        }
        return ids;
    }

    private static boolean hasQueuedPlaceholder(WorkflowRun run, FlowNode start) {
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return false;
        }
        for (FlowNode head : execution.getCurrentHeads()) {
            if (!belongsToStage(head, start) && head != start) {
                continue;
            }
            if (isResourceWait(head)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isResourceWait(FlowNode head) {
        if (head == null) {
            return false;
        }
        String function = head.getDisplayFunctionName();
        String name = head.getDisplayName();
        if (function != null && ("node".equals(function) || function.contains("placeholder") || function.contains("Executor"))) {
            return true;
        }
        return name != null && name.startsWith("Allocate node");
    }

    private static boolean belongsToStage(FlowNode node, FlowNode start) {
        if (node == start) {
            return true;
        }
        for (BlockStartNode block : node.iterateEnclosingBlocks()) {
            if (block == start || start.getId().equals(block.getId())) {
                return true;
            }
        }
        return false;
    }

    private static FlowNode latestNodeInStage(WorkflowRun run, FlowNode start) {
        FlowNode latest = start;
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return latest;
        }
        for (FlowNode node : new DepthFirstScanner().allNodes(execution)) {
            if (belongsToStage(node, start)) {
                latest = node;
            }
        }
        return latest;
    }

    private static FlowNode node(WorkflowRun run, String id) {
        FlowExecution execution = run.getExecution();
        if (execution == null) {
            return null;
        }
        try {
            return execution.getNode(id);
        } catch (IOException ex) {
            return null;
        }
    }

    private static FlowNode firstParent(FlowNode node) {
        List<FlowNode> parents = node.getParents();
        return parents == null || parents.isEmpty() ? null : parents.get(0);
    }

    private static FlowNode firstChildOutside(FlowNode end, FlowNode start) {
        // nodeAfter is optional for completed chunks; StatusAndTiming accepts null.
        return null;
    }

    static Collection<StageObservation> observeActive(WorkflowRun run) {
        List<StageObservation> observations = new ArrayList<StageObservation>();
        for (FlowNode start : topLevelStageStarts(run)) {
            Optional<StageObservation> observation = observe(run, start);
            if (observation.isPresent()) {
                observations.add(observation.get());
            }
        }
        return observations;
    }
}
