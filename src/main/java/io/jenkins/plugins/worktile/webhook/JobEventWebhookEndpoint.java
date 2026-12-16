package io.jenkins.plugins.worktile.webhook;

import hudson.Extension;
import hudson.Util;
import hudson.model.AbstractDescribableImpl;
import hudson.model.Descriptor;
import hudson.util.FormValidation;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.QueryParameter;

import java.io.Serializable;

/**
 * One Flow (or other) webhook URL configured on a Job.
 * Each PingCode Flow Jenkins trigger element exposes its own URL — add one endpoint per rule.
 */
public class JobEventWebhookEndpoint extends AbstractDescribableImpl<JobEventWebhookEndpoint>
        implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final int DEFAULT_TIMEOUT_MS = 30_000;

    private final String url;
    private final int timeoutMs;

    @DataBoundConstructor
    public JobEventWebhookEndpoint(String url, Integer timeoutMs) {
        this.url = Util.fixEmptyAndTrim(url);
        this.timeoutMs = timeoutMs == null || timeoutMs <= 0 ? DEFAULT_TIMEOUT_MS : timeoutMs;
    }

    public String getUrl() {
        return url;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public boolean isConfigured() {
        return url != null && !url.isEmpty();
    }

    @Extension
    public static class DescriptorImpl extends Descriptor<JobEventWebhookEndpoint> {
        @Override
        public String getDisplayName() {
            return "Webhook endpoint";
        }

        public FormValidation doCheckUrl(@QueryParameter String value) {
            String trimmed = Util.fixEmptyAndTrim(value);
            if (trimmed == null) {
                return FormValidation.error("Webhook URL is required");
            }
            if (!(trimmed.startsWith("http://") || trimmed.startsWith("https://"))) {
                return FormValidation.error("Webhook URL must start with http:// or https://");
            }
            return FormValidation.ok();
        }

        public FormValidation doCheckTimeoutMs(@QueryParameter String value) {
            if (value == null || value.trim().isEmpty()) {
                return FormValidation.ok();
            }
            try {
                int timeout = Integer.parseInt(value.trim());
                if (timeout <= 0) {
                    return FormValidation.error("Timeout must be a positive number of milliseconds");
                }
                return FormValidation.ok();
            } catch (NumberFormatException e) {
                return FormValidation.error("Timeout must be an integer");
            }
        }
    }
}
