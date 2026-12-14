package io.jenkins.plugins.worktile.pipeline;

import com.google.common.collect.ImmutableSet;
import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.sync.DeploySync;
import io.jenkins.plugins.worktile.sync.ProductBrand;
import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import java.io.Serializable;
import java.util.Set;

public class WTSendDeployStep extends Step implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String releaseName;

    private final String environmentName;

    @DataBoundSetter
    private String releaseURL;

    @DataBoundSetter
    private String specifiedWorkItems;

    @DataBoundSetter
    private boolean failOnError;

    @DataBoundSetter
    private String status;

    @DataBoundSetter
    private boolean isTagged;

    @DataBoundConstructor
    public WTSendDeployStep(String releaseName, String environmentName) {
        this.releaseName = releaseName;
        this.environmentName = environmentName;
    }

    @Override
    public StepExecution start(StepContext context) throws Exception {
        return new WTSendDeployStepExecution(context, this);
    }

    public static class WTSendDeployStepExecution extends SynchronousNonBlockingStepExecution<Boolean> {
        private static final long serialVersionUID = 1L;

        private final WTSendDeployStep step;

        public WTSendDeployStepExecution(StepContext context, WTSendDeployStep step) {
            super(context);
            this.step = step;
        }

        @Override
        public Boolean run() throws Exception {
            Run<?, ?> run = getContext().get(Run.class);
            FilePath workspace = getContext().get(FilePath.class);
            TaskListener listener = getContext().get(TaskListener.class);
            DeploySync.send(
                    run,
                    workspace,
                    listener,
                    step.status,
                    step.releaseName,
                    step.releaseURL,
                    step.specifiedWorkItems,
                    step.environmentName,
                    step.isTagged,
                    step.failOnError,
                    ProductBrand.WORKTILE);
            return true;
        }
    }

    @Extension
    public static class DescriptorImpl extends StepDescriptor {
        @Override
        public Set<Class<?>> getRequiredContext() {
            return ImmutableSet.of(Run.class, EnvVars.class, TaskListener.class, FilePath.class);
        }

        @Override
        public String getFunctionName() {
            return "worktileDeployRecord";
        }

        @org.jetbrains.annotations.NotNull
        @Override
        public String getDisplayName() {
            return "Send deploy result to worktile";
        }
    }
}
