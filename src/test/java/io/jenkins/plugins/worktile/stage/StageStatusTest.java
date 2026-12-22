package io.jenkins.plugins.worktile.stage;

import hudson.model.Result;
import hudson.model.queue.QueueTaskFuture;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.jenkinsci.plugins.workflow.actions.StageAction;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.graph.BlockStartNode;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.graphanalysis.DepthFirstScanner;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.pipelinegraphanalysis.GenericStatus;
import org.jenkinsci.plugins.workflow.support.steps.input.InputAction;
import org.jenkinsci.plugins.workflow.support.steps.input.InputStepExecution;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class StageStatusTest {
    @Rule public JenkinsRule j = new JenkinsRule();

    @Test public void successAndNestedParallelReportsOnlyTopLevel() throws Exception {
        WorkflowRun run = build(successScript());
        assertStatus(run, "编译", GenericStatus.SUCCESS);
        assertStatus(run, "生产部署", GenericStatus.SUCCESS);
        assertFalse(observe(run, findStage(run, "branch")).isPresent());
        assertFalse(observeNamed(run, "Declarative: Post Actions").isPresent());
    }

    @Test public void eightTerminalAndSkipStates() throws Exception {
        WorkflowRun success = build(successScript());
        assertStatus(success, "编译", GenericStatus.SUCCESS);

        WorkflowRun unstable = j.assertBuildStatus(Result.UNSTABLE, job("unstable",
                "pipeline { agent any; stages { stage('u') { steps { unstable 'x' } } } }").scheduleBuild2(0));
        assertStatus(unstable, "u", GenericStatus.UNSTABLE);

        WorkflowRun failure = j.assertBuildStatus(Result.FAILURE, job("fail",
                "pipeline { agent any; stages { stage('f') { steps { error 'x' } }; stage('later') { steps { echo 'no' } } } }")
                .scheduleBuild2(0));
        assertStatus(failure, "f", GenericStatus.FAILURE);

        WorkflowRun skipped = build("pipeline { agent any; stages { stage('skip') { when { expression { false } }; steps { echo 'x' } }; stage('ok') { steps { echo 'y' } } } }");
        assertStatus(skipped, "skip", GenericStatus.NOT_EXECUTED);
        assertStatus(skipped, "ok", GenericStatus.SUCCESS);
    }

    @Test public void inProgressPausedResumeQueuedAndAborted() throws Exception {
        WorkflowJob sleeping = job("sleep", "pipeline { agent any; stages { stage('build') { steps { echo 'stage-running'; sleep 20 } } } }");
        QueueTaskFuture<WorkflowRun> sleepingFuture = sleeping.scheduleBuild2(0);
        WorkflowRun sleepingRun = sleepingFuture.waitForStart();
        j.waitForMessage("stage-running", sleepingRun);
        assertStatus(sleepingRun, "build", GenericStatus.IN_PROGRESS);
        sleepingRun.getExecutor().interrupt();
        j.assertBuildStatus(Result.ABORTED, sleepingFuture);
        assertStatus(sleepingRun, "build", GenericStatus.ABORTED);

        WorkflowJob input = job("input", "pipeline { agent any; stages { stage('ask') { steps { echo 'waiting-input'; input 'ok' } } } }");
        QueueTaskFuture<WorkflowRun> inputFuture = input.scheduleBuild2(0);
        WorkflowRun inputRun = inputFuture.waitForStart();
        j.waitForMessage("waiting-input", inputRun);
        waitForInput(inputRun);
        assertStatus(inputRun, "ask", GenericStatus.PAUSED_PENDING_INPUT);
        proceed(inputRun);
        j.assertBuildStatusSuccess(inputFuture);
        assertStatus(inputRun, "ask", GenericStatus.SUCCESS);

        WorkflowJob queued = job("queued",
                "pipeline { agent none; stages { stage('wait-agent') { agent { label 'pingcode-missing-agent' }; steps { echo 'x' } } } }");
        QueueTaskFuture<WorkflowRun> queuedFuture = queued.scheduleBuild2(0);
        WorkflowRun queuedRun = queuedFuture.waitForStart();
        waitForStatus(queuedRun, "wait-agent", GenericStatus.QUEUED, 15);
        queuedRun.getExecutor().interrupt();
        queuedFuture.get(30, TimeUnit.SECONDS);
    }

    @Test public void parallelWaitKeepsParentInProgressWhileAnotherBranchRuns() throws Exception {
        WorkflowJob job = job("parallel",
                "pipeline { agent any; stages { stage('parent') { parallel { stage('wait') { steps { echo 'branch-wait'; input 'ok' } }; stage('work') { steps { echo 'branch-work'; sleep 20 } } } } } }");
        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(0);
        WorkflowRun run = future.waitForStart();
        j.waitForMessage("branch-wait", run);
        j.waitForMessage("branch-work", run);
        waitForInput(run);
        Optional<StageObservation> observation = observe(run, findStage(run, "parent"));
        assertTrue(observation.isPresent());
        assertEquals("一支等待、一支执行时父阶段应保持执行中", GenericStatus.IN_PROGRESS, observation.get().getStatus());
        assertFalse(observe(run, findStage(run, "wait")).isPresent());
        run.getExecutor().interrupt();
        future.get(30, TimeUnit.SECONDS);
    }

    @Test public void runningBuildKeepsRevisionModelAfterJobScriptChange() throws Exception {
        WorkflowJob job = job("rev", "pipeline { agent any; stages { stage('old-stage') { steps { echo 'rev-running'; sleep 20 } } } }");
        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(0);
        WorkflowRun run = future.waitForStart();
        j.waitForMessage("rev-running", run);
        job.setDefinition(new CpsFlowDefinition("pipeline { agent any; stages { stage('new-stage') { steps { echo 'x' } } } }", true));
        assertStatus(run, "old-stage", GenericStatus.IN_PROGRESS);
        assertFalse(observeNamed(run, "new-stage").isPresent());
        run.getExecutor().interrupt();
        future.get(30, TimeUnit.SECONDS);
    }

    @Test public void scriptedPipelineHasNoTrustedModel() throws Exception {
        WorkflowRun run = build("node { stage('x') { echo 'x' } }");
        assertFalse(observeNamed(run, "x").isPresent());
    }

    private WorkflowRun build(String script) throws Exception {
        return j.assertBuildStatusSuccess(job("p-" + Math.abs(script.hashCode()), script).scheduleBuild2(0));
    }

    private WorkflowJob job(String name, String script) throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, name);
        job.setDefinition(new CpsFlowDefinition(script, true));
        return job;
    }

    private static String successScript() {
        return "pipeline { agent any; stages { stage('编译') { steps { echo 'x' } }; stage('生产部署') { parallel { stage('branch') { steps { echo 'y' } } } } } }";
    }

    private void assertStatus(WorkflowRun run, String stage, GenericStatus expected) throws Exception {
        Optional<StageObservation> observation = observe(run, findStage(run, stage));
        assertTrue("missing observation for " + stage, observation.isPresent());
        assertEquals(stage, observation.get().getName());
        assertEquals(expected, observation.get().getStatus());
        assertEquals(findStage(run, stage).getId(), observation.get().getNodeId());
    }

    private Optional<StageObservation> observeNamed(WorkflowRun run, String stage) throws Exception {
        FlowNode node = findStageOrNull(run, stage);
        return node == null ? Optional.<StageObservation>empty() : observe(run, node);
    }

    private Optional<StageObservation> observe(WorkflowRun run, FlowNode node) throws Exception {
        return StageStatusResolver.observe(run, node);
    }

    private FlowNode findStage(WorkflowRun run, String name) throws Exception {
        FlowNode node = findStageOrNull(run, name);
        if (node == null) {
            StringBuilder detail = new StringBuilder();
            detail.append(" execution=").append(run.getExecution() != null);
            if (run.getExecution() != null) {
                List<FlowNode> nodes = new DepthFirstScanner().allNodes(run.getExecution());
                detail.append(" nodes=").append(nodes.size());
                for (FlowNode candidate : nodes) {
                    StageAction action = candidate.getAction(StageAction.class);
                    detail.append(" | ").append(candidate.getClass().getSimpleName())
                            .append('#').append(candidate.getId())
                            .append(':').append(candidate.getDisplayName())
                            .append('/').append(candidate.getDisplayFunctionName())
                            .append("/block=").append(candidate instanceof BlockStartNode)
                            .append("/name=").append(StageStatusResolver.stageName(candidate));
                    if (action != null) detail.append("[stage=").append(action.getStageName()).append(']');
                }
            }
            fail("missing stage node " + name + detail);
        }
        return node;
    }

    private FlowNode findStageOrNull(WorkflowRun run, String name) throws Exception {
        if (run.getExecution() == null) return null;
        List<FlowNode> nodes = new DepthFirstScanner().allNodes(run.getExecution());
        for (FlowNode node : nodes) {
            if (name.equals(node.getDisplayName()) && node instanceof BlockStartNode) {
                return node;
            }
        }
        return null;
    }

    private void waitForInput(WorkflowRun run) throws Exception {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            InputAction action = run.getAction(InputAction.class);
            if (action != null && !action.getExecutions().isEmpty()) return;
            Thread.sleep(100);
        }
        fail("input did not start");
    }

    private void proceed(WorkflowRun run) throws Exception {
        InputAction action = run.getAction(InputAction.class);
        InputStepExecution execution = action.getExecutions().get(0);
        execution.proceed(null);
    }

    private void waitForStatus(WorkflowRun run, String stage, GenericStatus expected, int seconds) throws Exception {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        AssertionError last = null;
        while (System.currentTimeMillis() < deadline) {
            try {
                FlowNode node = findStageOrNull(run, stage);
                if (node != null) {
                    Optional<StageObservation> observation = observe(run, node);
                    if (observation.isPresent() && observation.get().getStatus() == expected) return;
                }
            } catch (AssertionError e) {
                last = e;
            } catch (Exception ignored) {
            }
            Thread.sleep(200);
        }
        if (last != null) throw last;
        String detail = "";
        try {
            FlowNode node = findStageOrNull(run, stage);
            Optional<StageObservation> observation = node == null ? Optional.<StageObservation>empty() : observe(run, node);
            detail = " node=" + (node != null) + " status=" + (observation.isPresent() ? observation.get().getStatus() : "none");
            if (run.getExecution() != null) {
                detail += " heads=";
                for (FlowNode head : run.getExecution().getCurrentHeads()) {
                    detail += head.getDisplayName() + "/" + head.getDisplayFunctionName() + ",";
                }
            }
        } catch (Exception e) {
            detail = " " + e;
        }
        fail("stage " + stage + " did not reach " + expected + detail);
    }
}
