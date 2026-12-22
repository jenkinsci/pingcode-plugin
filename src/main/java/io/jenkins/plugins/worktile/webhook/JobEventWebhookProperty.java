package io.jenkins.plugins.worktile.webhook;

import hudson.Extension;
import hudson.model.Job;
import hudson.model.JobProperty;
import hudson.model.JobPropertyDescriptor;
import org.kohsuke.stapler.DataBoundConstructor;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Job-level configuration: PingCode Job event webhooks.
 * Paste one or more Flow webhook URLs (each Flow Jenkins trigger has its own address).
 */
public class JobEventWebhookProperty extends JobProperty<Job<?, ?>> {
    private final List<JobEventWebhookEndpoint> endpoints;

    @DataBoundConstructor
    public JobEventWebhookProperty(List<JobEventWebhookEndpoint> endpoints) {
        this.endpoints =
                endpoints == null ? new ArrayList<JobEventWebhookEndpoint>() : new ArrayList<>(endpoints);
    }

    @Nonnull
    public List<JobEventWebhookEndpoint> getEndpoints() {
        return Collections.unmodifiableList(endpoints);
    }

    @Nonnull
    public List<JobEventWebhookEndpoint> getStageEndpoints() {
        List<JobEventWebhookEndpoint> stageEndpoints = new ArrayList<>();
        for (JobEventWebhookEndpoint endpoint : endpoints) {
            if (endpoint != null && endpoint.isConfigured() && endpoint.matchesStageEvent()) {
                stageEndpoints.add(endpoint);
            }
        }
        return Collections.unmodifiableList(stageEndpoints);
    }

    @CheckForNull
    public static JobEventWebhookProperty of(Job<?, ?> job) {
        if (job == null) {
            return null;
        }
        return job.getProperty(JobEventWebhookProperty.class);
    }

    @Extension
    public static class DescriptorImpl extends JobPropertyDescriptor {
        @Override
        public String getDisplayName() {
            return "PingCode: Job event webhooks";
        }

        @Override
        public boolean isApplicable(Class<? extends Job> jobType) {
            return true;
        }
    }
}
