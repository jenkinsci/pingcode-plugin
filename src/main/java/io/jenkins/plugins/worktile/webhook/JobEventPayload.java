package io.jenkins.plugins.worktile.webhook;

import java.util.Map;

/**
 * Notification-plugin-compatible job event body posted to Flow webhooks.
 * Field names are serialized with lower_case_with_underscores (e.g. {@code full_url}).
 */
public class JobEventPayload {
    public String name;
    public String displayName;
    public String url;
    public Build build;

    public static class Build {
        public String fullUrl;
        public int number;
        public long queueId;
        public long timestamp;
        public long duration;
        public String phase;
        public String status;
        public String url;
        public String notes;
        public Scm scm;
        public Map<String, String> parameters;
    }

    public static class Scm {
        public String url;
        public String branch;
        public String commit;
    }
}
