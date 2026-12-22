package io.jenkins.plugins.worktile.stage;

import hudson.Extension;
import hudson.model.Executor;
import hudson.model.Queue;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.listeners.RunListener;
import hudson.model.queue.QueueListener;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import jenkins.model.Jenkins;
import jenkins.util.Timer;
import org.jenkinsci.plugins.workflow.flow.FlowExecution;
import org.jenkinsci.plugins.workflow.flow.FlowExecutionOwner;
import org.jenkinsci.plugins.workflow.flow.GraphListener;
import org.jenkinsci.plugins.workflow.graph.FlowNode;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/** Observes Pipeline graphs and emits top-level stage status changes. */
@Extension
public final class StageGraphListener implements GraphListener {
    @Override
    public void onNewHead(FlowNode node) {
        WorkflowRun run = runOf(node);
        if (run == null) {
            return;
        }
        Optional<StageObservation> observation = StageStatusResolver.observe(run, node);
        if (observation.isPresent()) {
            StageOutbox.enqueue(run, observation.get());
        }
        StageOutbox.recheck(run);
    }

    static WorkflowRun runOf(FlowNode node) {
        if (node == null) {
            return null;
        }
        try {
            FlowExecution execution = node.getExecution();
            if (execution == null) {
                return null;
            }
            FlowExecutionOwner owner = execution.getOwner();
            if (owner == null || owner.getExecutable() == null) {
                return null;
            }
            if (owner.getExecutable() instanceof WorkflowRun) {
                return (WorkflowRun) owner.getExecutable();
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    @Extension
    public static final class StageRunListener extends RunListener<Run<?, ?>> {
        @Override
        public void onStarted(Run<?, ?> run, TaskListener listener) {
            recheck(run);
        }

        @Override
        public void onCompleted(Run<?, ?> run, TaskListener listener) {
            recheck(run);
        }

        @Override
        public void onFinalized(Run<?, ?> run) {
            recheck(run);
            if (run instanceof WorkflowRun) {
                StageOutbox.replay((WorkflowRun) run);
            }
        }

        private static void recheck(Run<?, ?> run) {
            if (run instanceof WorkflowRun) {
                StageOutbox.recheck((WorkflowRun) run);
            }
        }
    }

    @Extension
    public static final class StageQueueListener extends QueueListener {
        @Override
        public void onEnterWaiting(Queue.WaitingItem item) {
            recheckExecutables();
        }

        @Override
        public void onLeft(Queue.LeftItem item) {
            recheckExecutables();
        }
    }

    @Extension
    public static final class StageRecheck extends hudson.model.PeriodicWork {
        @Override
        public long getRecurrencePeriod() {
            return TimeUnit.SECONDS.toMillis(1);
        }

        @Override
        protected void doRun() {
            recheckExecutables();
        }
    }

    @Extension
    public static final class ReplayOnBoot extends hudson.model.AsyncPeriodicWork {
        public ReplayOnBoot() {
            super("PingCode stage outbox replay");
        }

        @Override
        public long getRecurrencePeriod() {
            return TimeUnit.HOURS.toMillis(1);
        }

        @Override
        protected void execute(TaskListener listener) {
            Jenkins jenkins = Jenkins.getInstanceOrNull();
            if (jenkins == null) {
                return;
            }
            for (hudson.model.Job<?, ?> job : hudson.model.Items.getAllItems(jenkins, hudson.model.Job.class)) {
                for (Run<?, ?> run : job.getBuilds()) {
                    if (run instanceof WorkflowRun) {
                        StageOutbox.replay((WorkflowRun) run);
                    }
                }
            }
        }
    }

    static void recheckExecutables() {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins == null) {
            return;
        }
        for (hudson.model.Computer computer : jenkins.getComputers()) {
            if (computer == null) {
                continue;
            }
            for (Executor executor : computer.getExecutors()) {
                Queue.Executable executable = executor.getCurrentExecutable();
                if (executable instanceof WorkflowRun) {
                    StageOutbox.recheck((WorkflowRun) executable);
                }
            }
            for (Executor executor : computer.getOneOffExecutors()) {
                Queue.Executable executable = executor.getCurrentExecutable();
                if (executable instanceof WorkflowRun) {
                    StageOutbox.recheck((WorkflowRun) executable);
                }
            }
        }
    }
}
