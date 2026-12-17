package io.jenkins.plugins.worktile.pipeline;

import com.google.common.collect.ImmutableSet;
import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.Util;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import io.jenkins.plugins.worktile.webhook.JobEventPusher;
import io.jenkins.plugins.worktile.webhook.JobEventRunListener;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;
import org.jetbrains.annotations.NotNull;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;

import java.io.Serializable;
import java.util.Set;

/**
 * Pipeline step to post a Notification-compatible job event with a custom {@code build.status}.
 *
 * <pre>
 * pingcodeJobEvent(status: 'waiting_approval')
 * pingcodeJobEvent(status: 'approved', phase: 'COMPLETED', notes: 'LGTM')
 * </pre>
 */
public class PCJobEventStep extends Step implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String status;

    private String phase;

    private String notes;

    private boolean failOnError;

    @DataBoundConstructor
    public PCJobEventStep(String status) {
        this.status = Util.fixEmptyAndTrim(status);
    }

    public String getStatus() {
        return status;
    }

    public String getPhase() {
        return phase;
    }

    @DataBoundSetter
    public void setPhase(String phase) {
        this.phase = Util.fixEmptyAndTrim(phase);
    }

    public String getNotes() {
        return notes;
    }

    @DataBoundSetter
    public void setNotes(String notes) {
        this.notes = Util.fixEmptyAndTrim(notes);
    }

    public boolean isFailOnError() {
        return failOnError;
    }

    @DataBoundSetter
    public void setFailOnError(boolean failOnError) {
        this.failOnError = failOnError;
    }

    @Override
    public StepExecution start(StepContext context) throws Exception {
        return new Execution(context, this);
    }

    public static class Execution extends SynchronousNonBlockingStepExecution<Boolean> {
        private static final long serialVersionUID = 1L;

        private final PCJobEventStep step;

        public Execution(StepContext context, PCJobEventStep step) {
            super(context);
            this.step = step;
        }

        @Override
        public Boolean run() throws Exception {
            Run<?, ?> run = getContext().get(Run.class);
            TaskListener listener = getContext().get(TaskListener.class);
            try {
                boolean ok =
                        JobEventPusher.pushCustom(
                                run, listener, step.phase, step.status, step.notes);
                if (!ok && step.failOnError) {
                    throw new IllegalStateException(
                            "pingcodeJobEvent failed to post custom status '" + step.status + "'");
                }
                return ok;
            } catch (IllegalArgumentException e) {
                if (step.failOnError) {
                    throw e;
                }
                if (listener != null) {
                    listener.error("[PingCode] " + e.getMessage());
                }
                return false;
            }
        }
    }

    @Extension
    public static class DescriptorImpl extends StepDescriptor {
        @Override
        public Set<Class<?>> getRequiredContext() {
            return ImmutableSet.of(Run.class, EnvVars.class, TaskListener.class, FilePath.class, Launcher.class);
        }

        @Override
        public String getFunctionName() {
            return "pingcodeJobEvent";
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return "PingCode: post custom job event status";
        }

        public ListBoxModel doFillPhaseItems() {
            ListBoxModel model = new ListBoxModel();
            model.add("NONE (manual / custom)", JobEventPusher.PHASE_NONE);
            model.add("QUEUED", JobEventRunListener.PHASE_QUEUED);
            model.add("STARTED", JobEventRunListener.PHASE_STARTED);
            model.add("COMPLETED", JobEventRunListener.PHASE_COMPLETED);
            model.add("FINALIZED", JobEventRunListener.PHASE_FINALIZED);
            return model;
        }

        public FormValidation doCheckStatus(@QueryParameter String value) {
            if (Util.fixEmptyAndTrim(value) == null) {
                return FormValidation.error("status is required (any non-empty string)");
            }
            return FormValidation.ok();
        }

        public FormValidation doCheckPhase(@QueryParameter String value) {
            if (Util.fixEmptyAndTrim(value) == null) {
                return FormValidation.ok();
            }
            try {
                JobEventPusher.normalizePhase(value);
                return FormValidation.ok();
            } catch (IllegalArgumentException e) {
                return FormValidation.error(e.getMessage());
            }
        }
    }
}
