package io.jenkins.plugins.worktile.pipeline;

import java.io.Serializable;
import java.util.Set;

import com.google.common.collect.ImmutableSet;

import org.jenkinsci.plugins.workflow.steps.Step;
import org.jenkinsci.plugins.workflow.steps.StepContext;
import org.jenkinsci.plugins.workflow.steps.StepDescriptor;
import org.jenkinsci.plugins.workflow.steps.StepExecution;
import org.jenkinsci.plugins.workflow.steps.SynchronousNonBlockingStepExecution;
import org.jetbrains.annotations.NotNull;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;

import hudson.EnvVars;
import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.sync.BuildSync;
import io.jenkins.plugins.worktile.sync.ProductBrand;

public class WTSendBuildStep extends Step implements Serializable {
    private static final long serialVersionUID = 1L;

    @DataBoundSetter
    private String overviewPattern;

    @DataBoundSetter
    private String defaultSummary;

    @DataBoundSetter
    private boolean failOnError;

    @DataBoundSetter
    private String status;

    @DataBoundSetter
    private String resultURL;

    @DataBoundSetter
    private String specifiedWorkItems;

    @DataBoundConstructor
    public WTSendBuildStep() {
    }

    @Override
    public StepExecution start(StepContext context) throws Exception {
        return new WTSendBuildStepExecution(context, this);
    }

    public static class WTSendBuildStepExecution extends SynchronousNonBlockingStepExecution<Boolean> {
        private static final long serialVersionUID = 1L;

        private final WTSendBuildStep step;

        public WTSendBuildStepExecution(StepContext context, WTSendBuildStep step) {
            super(context);
            this.step = step;
        }

        @Override
        public Boolean run() throws Exception {
            Run<?, ?> run = getContext().get(Run.class);
            TaskListener listener = getContext().get(TaskListener.class);
            FilePath workspace = getContext().get(FilePath.class);
            BuildSync.send(
                    run,
                    workspace,
                    listener,
                    step.status,
                    step.overviewPattern,
                    step.defaultSummary,
                    step.resultURL,
                    step.specifiedWorkItems,
                    step.failOnError,
                    ProductBrand.WORKTILE);
            return true;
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
            return "worktileBuildRecord";
        }

        @NotNull
        public String getDisplayName() {
            return "Send build result to worktile";
        }
    }
}
