package io.jenkins.plugins.worktile.webhook;

/**
 * Notification-plugin-compatible job event body posted to Flow webhooks.
 * Field names are serialized with lower_case_with_underscores (e.g. {@code full_url}).
 */
public class JobEventPayload {
    public String name;
    public String url;
    public Build build;

    public static class Build {
        public String fullUrl;
        public int number;
        public String phase;
        public String status;
        public String url;
    }
}
