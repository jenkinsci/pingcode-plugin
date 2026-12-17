package io.jenkins.plugins.worktile;

import hudson.Extension;
import hudson.FilePath;
import hudson.Launcher;
import hudson.Util;
import hudson.model.AbstractProject;
import hudson.model.Run;
import hudson.model.TaskListener;
import java.io.IOException;
import hudson.tasks.BuildStepDescriptor;
import hudson.tasks.Notifier;
import hudson.tasks.Publisher;
import hudson.util.FormValidation;
import io.jenkins.plugins.worktile.sync.DeploySync;
import io.jenkins.plugins.worktile.sync.ProductBrand;
import jenkins.tasks.SimpleBuildStep;
import net.sf.json.JSONObject;
import org.jetbrains.annotations.NotNull;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.DataBoundSetter;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest;

public class WTDeployNotifier extends Notifier implements SimpleBuildStep {
    private String environmentName;

    private String releaseName;

    private String releaseUrl;

    private String specifiedWorkItems;

    private boolean tagged;

    @DataBoundConstructor
    public WTDeployNotifier(final String releaseName, final String environmentName, final String releaseUrl,
            final String specifiedWorkItems, boolean tagged) {
        setReleaseName(releaseName);
        setReleaseUrl(releaseUrl);
        setSpecifiedWorkItems(specifiedWorkItems);
        setEnvironmentName(environmentName);
        setTagged(tagged);
    }

    public boolean getTagged() {
        return tagged;
    }

    public void setTagged(boolean tagged) {
        this.tagged = tagged;
    }

    @Override
    public void perform(@NotNull Run<?, ?> run, @NotNull FilePath workspace, @NotNull Launcher launcher,
            @NotNull TaskListener listener) throws IOException {
        DeploySync.send(
                run,
                workspace,
                listener,
                null,
                getReleaseName(),
                getReleaseUrl(),
                getSpecifiedWorkItems(),
                getEnvironmentName(),
                tagged,
                false,
                ProductBrand.PINGCODE);
    }

    public String getReleaseName() {
        return releaseName;
    }

    @DataBoundSetter
    public void setReleaseName(final String releaseName) {
        this.releaseName = Util.fixEmptyAndTrim(releaseName);
    }

    public String getReleaseUrl() {
        return releaseUrl;
    }

    @DataBoundSetter
    public void setReleaseUrl(final String releaseUrl) {
        this.releaseUrl = Util.fixEmptyAndTrim(releaseUrl);
    }

    public String getSpecifiedWorkItems() {
        return specifiedWorkItems;
    }

    @DataBoundSetter
    public void setSpecifiedWorkItems(final String specifiedWorkItems) {
        this.specifiedWorkItems = specifiedWorkItems;
    }

    public String getEnvironmentName() {
        return environmentName;
    }

    @DataBoundSetter
    public void setEnvironmentName(String environment) {
        this.environmentName = Util.fixEmptyAndTrim(environment);
    }

    @Extension
    public static final class Descriptor extends BuildStepDescriptor<Publisher> {
        public Descriptor() {
            load();
        }

        @SuppressWarnings("rawtypes")
        @Override
        public boolean isApplicable(@NotNull final Class<? extends AbstractProject> item) {
            return true;
        }

        @Override
        public String getDisplayName() {
            return Messages.WTDeployNotifier_DisplayName();
        }

        @Override
        public WTDeployNotifier newInstance(final StaplerRequest request, @NotNull final JSONObject formData) {
            assert request != null;
            return request.bindJSON(WTDeployNotifier.class, formData);
        }

        @Override
        public boolean configure(StaplerRequest request, JSONObject formData) throws FormException {
            save();
            return super.configure(request, formData);
        }

        public FormValidation doCheckReleaseName(
                @QueryParameter(value = "releaseName", fixEmpty = true) String releaseName) {
            if (WTHelper.isBlank(releaseName)) {
                return FormValidation.error(Messages.WTDeployNotifier_ReleaseNameEmpty());
            }
            return FormValidation.ok();
        }

        public FormValidation doCheckEnvironmentName(
                @QueryParameter(value = "environmentName", fixEmpty = true) String environmentName) {
            if (WTHelper.isBlank(environmentName)) {
                return FormValidation.error(Messages.WTDeployNotifier_EnvironmentEmpty());
            }
            return FormValidation.ok();
        }
    }
}
