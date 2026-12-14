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
import io.jenkins.plugins.worktile.sync.BuildSync;
import io.jenkins.plugins.worktile.sync.ProductBrand;
import jenkins.tasks.SimpleBuildStep;
import net.sf.json.JSONObject;
import org.jetbrains.annotations.NotNull;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.StaplerRequest;

import javax.annotation.Nonnull;
import java.io.IOException;

public class WTBuildNotifier extends Notifier implements SimpleBuildStep {

    private String overview;

    private String defaultSummary;

    private String resultURL;

    private String specifiedWorkItems;

    @DataBoundConstructor
    public WTBuildNotifier(String overview, String defaultSummary, final String resultURL,
            final String specifiedWorkItems) {
        setOverview(overview);
        setDefaultSummary(defaultSummary);
        setResultURL(resultURL);
        setSpecifiedWorkItems(specifiedWorkItems);
    }

    public String getResultURL() {
        return resultURL;
    }

    @DataBoundSetter
    public void setResultURL(String resultURL) {
        this.resultURL = resultURL;
    }

    public String getSpecifiedWorkItems() {
        return specifiedWorkItems;
    }

    @DataBoundSetter
    public void setSpecifiedWorkItems(final String specifiedWorkItems) {
        this.specifiedWorkItems = specifiedWorkItems;
    }

    public String getDefaultSummary() {
        return defaultSummary;
    }

    @DataBoundSetter
    public void setDefaultSummary(String defaultSummary) {
        this.defaultSummary = Util.fixEmptyAndTrim(defaultSummary);
    }

    @Override
    public void perform(@Nonnull Run<?, ?> run, @Nonnull FilePath workspace, @Nonnull Launcher launcher,
            @Nonnull TaskListener listener) throws IOException, InternalError {
        BuildSync.send(
                run,
                workspace,
                listener,
                null,
                getOverview(),
                getDefaultSummary(),
                getResultURL(),
                getSpecifiedWorkItems(),
                false,
                ProductBrand.PINGCODE);
    }

    public String getOverview() {
        return overview;
    }

    @DataBoundSetter
    public void setOverview(String overview) {
        this.overview = Util.fixEmptyAndTrim(overview);
    }

    @Override
    public BuildStepMonitor getRequiredMonitorService() {
        return BuildStepMonitor.NONE;
    }

    @Extension
    public static class Descriptor extends BuildStepDescriptor<Publisher> {
        public Descriptor() {
            super(WTBuildNotifier.class);
        }

        @SuppressWarnings("rawtypes")
        @Override
        public boolean isApplicable(Class<? extends AbstractProject> jobType) {
            return true;
        }

        @NotNull
        @Override
        public String getDisplayName() {
            return Messages.WTBuildNotifier_DisplayName();
        }

        @Override
        public WTBuildNotifier newInstance(StaplerRequest request, @NotNull JSONObject formData) throws FormException {
            assert request != null;
            return request.bindJSON(WTBuildNotifier.class, formData);
        }
    }
}
