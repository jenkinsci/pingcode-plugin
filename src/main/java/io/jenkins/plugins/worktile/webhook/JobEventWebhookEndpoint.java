package io.jenkins.plugins.worktile.webhook;

import hudson.Extension;
import hudson.Util;
import hudson.model.AbstractDescribableImpl;
import hudson.model.Descriptor;
import hudson.util.FormValidation;
import hudson.util.ListBoxModel;
import org.kohsuke.stapler.DataBoundConstructor;
import org.kohsuke.stapler.QueryParameter;

import java.io.Serializable;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One Flow (or other) webhook URL configured on a Job.
 * Each PingCode Flow Jenkins trigger element exposes its own URL — add one endpoint per rule.
 *
 * <p>UI fields mirror the Notification plugin essentials: Event, URL, Timeout, Retries, Branch.
 */
public class JobEventWebhookEndpoint extends AbstractDescribableImpl<JobEventWebhookEndpoint>
        implements Serializable {
    private static final long serialVersionUID = 2L;

    public static final int DEFAULT_TIMEOUT_MS = 30_000;
    public static final int DEFAULT_RETRIES = 0;
    public static final String DEFAULT_EVENT = "all";
    public static final String STAGE_EVENT = "pipeline_stage";
    public static final String DEFAULT_BRANCH = ".*";

    private final String event;
    private final String url;
    private final int timeoutMs;
    private final int retries;
    private final String branch;

    @DataBoundConstructor
    public JobEventWebhookEndpoint(
            String event, String url, Integer timeoutMs, Integer retries, String branch) {
        this.event = normalizeEvent(event);
        this.url = Util.fixEmptyAndTrim(url);
        this.timeoutMs = timeoutMs == null || timeoutMs <= 0 ? DEFAULT_TIMEOUT_MS : timeoutMs;
        this.retries = retries == null || retries < 0 ? DEFAULT_RETRIES : retries;
        String trimmedBranch = Util.fixEmptyAndTrim(branch);
        this.branch = trimmedBranch == null ? DEFAULT_BRANCH : trimmedBranch;
    }

    private static String normalizeEvent(String event) {
        String trimmed = Util.fixEmptyAndTrim(event);
        if (trimmed == null) {
            return DEFAULT_EVENT;
        }
        return trimmed.toLowerCase();
    }

    public String getEvent() {
        return event;
    }

    public String getUrl() {
        return url;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public int getRetries() {
        return retries;
    }

    public String getBranch() {
        return branch;
    }

    public boolean isConfigured() {
        return url != null && !url.isEmpty();
    }

    /**
     * Whether this endpoint should fire for the given lifecycle phase
     * ({@code QUEUED}/{@code STARTED}/{@code COMPLETED}/{@code FINALIZED}).
     */
    public boolean matchesPhase(String phase) {
        if (phase == null || phase.isEmpty() || matchesStageEvent()) {
            return false;
        }
        if (event == null
                || event.isEmpty()
                || DEFAULT_EVENT.equalsIgnoreCase(event)
                || "all events".equalsIgnoreCase(event)) {
            return true;
        }
        return event.equalsIgnoreCase(phase);
    }

    /** Stage events use an independent subscription and never ride lifecycle endpoints. */
    public boolean matchesStageEvent() {
        return STAGE_EVENT.equalsIgnoreCase(event);
    }

    /**
     * Whether the run's branch matches this endpoint's branch regex.
     * When {@code branchName} is blank (e.g. freestyle without SCM), always matches.
     */
    public boolean matchesBranch(String branchName) {
        String candidate = Util.fixEmptyAndTrim(branchName);
        if (candidate == null) {
            return true;
        }
        // Strip common remotes prefix: origin/feature -> feature
        if (candidate.startsWith("origin/")) {
            candidate = candidate.substring("origin/".length());
        }
        if (candidate.startsWith("refs/heads/")) {
            candidate = candidate.substring("refs/heads/".length());
        }
        try {
            return Pattern.compile(branch).matcher(candidate).matches();
        } catch (PatternSyntaxException e) {
            return false;
        }
    }

    @Extension
    public static class DescriptorImpl extends Descriptor<JobEventWebhookEndpoint> {
        @Override
        public String getDisplayName() {
            return "PingCode webhook";
        }

        public ListBoxModel doFillEventItems() {
            ListBoxModel model = new ListBoxModel();
            model.add("All Events", "all");
            model.add("Job Queued", "queued");
            model.add("Job Started", "started");
            model.add("Job Completed", "completed");
            model.add("Job Finalized", "finalized");
            model.add("Pipeline Stage", STAGE_EVENT);
            return model;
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

        public FormValidation doCheckRetries(@QueryParameter String value) {
            if (value == null || value.trim().isEmpty()) {
                return FormValidation.ok();
            }
            try {
                int n = Integer.parseInt(value.trim());
                if (n < 0) {
                    return FormValidation.error("Retries must be zero or a positive integer");
                }
                return FormValidation.ok();
            } catch (NumberFormatException e) {
                return FormValidation.error("Retries must be an integer");
            }
        }

        public FormValidation doCheckBranch(@QueryParameter String value) {
            String trimmed = Util.fixEmptyAndTrim(value);
            if (trimmed == null) {
                return FormValidation.ok();
            }
            try {
                Pattern.compile(trimmed);
                return FormValidation.ok();
            } catch (PatternSyntaxException e) {
                return FormValidation.error("Invalid regular expression: " + e.getDescription());
            }
        }
    }
}
