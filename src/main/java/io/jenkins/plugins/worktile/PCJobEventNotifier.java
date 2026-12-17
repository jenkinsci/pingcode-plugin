package io.jenkins.plugins.worktile;

import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.Util;
import hudson.model.AbstractProject;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.BuildStepMonitor;
import hudson.tasks.Notifier;
import hudson.tasks.Publisher;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import io.jenkins.plugins.worktile.webhook.JobEventPusher;
import io.jenkins.plugins.worktile.webhook.JobEventRunListener;
import jenkins.tasks.SimpleBuildStep;
import net.sf.json.JSONObject;
import org.jetbrains.annotations.NotNull;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest;

import javax.annotation.Nonnull;
import java.io.IOException;

/**
 * Freestyle post-build action: post a custom {@code build.status} to Job-configured Flow webhooks.
 */
public class PCJobEventNotifier extends Notifier implements SimpleBuildStep {

    private final String status;
    private String phase;
    private String notes;
    private boolean failOnError;

    @DataBoundConstructor
    public PCJobEventNotifier(String status) {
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
    public void perform(
            @Nonnull Run<?, ?> run,
            @Nonnull FilePath workspace,
            @Nonnull Launcher launcher,
            @Nonnull TaskListener listener)
            throws IOException {
        try {
            boolean ok = JobEventPusher.pushCustom(run, listener, phase, status, notes);
            if (!ok && failOnError) {
                throw new IOException("PingCode custom job event failed for status '" + status + "'");
            }
        } catch (IllegalArgumentException e) {
            if (failOnError) {
                throw new IOException(e.getMessage(), e);
            }
            listener.error("[PingCode] " + e.getMessage());
        }
    }

    @Override
    public BuildStepMonitor getRequiredMonitorService() {
        return BuildStepMonitor.NONE;
    }

    @Extension
    public static class Descriptor extends BuildStepDescriptor<Publisher> {
        public Descriptor() {
            super(PCJobEventNotifier.class);
        }

        @SuppressWarnings("rawtypes")
        @Override
        public boolean isApplicable(Class<? extends AbstractProject> jobType) {
            return true;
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
                return FormValidation.error("status is required");
            }
            return FormValidation.ok();
        }

        @Override
        public PCJobEventNotifier newInstance(StaplerRequest request, @NotNull JSONObject formData)
                throws FormException {
            assert request != null;
            return request.bindJSON(PCJobEventNotifier.class, formData);
        }
    }
}
