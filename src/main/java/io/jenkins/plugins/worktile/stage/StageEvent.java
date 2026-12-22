package io.jenkins.plugins.worktile.stage;

import com.google.gson.JsonObject;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/** Builds the v1 pipeline_stage_status_changed payload. */
public final class StageEvent {
    public static final String EVENT_TYPE = "pipeline_stage_status_changed";
    public static final int VERSION = 1;

    private StageEvent() {}

    public static JsonObject create(
            WorkflowRun run, StageObservation observation, String eventId, int sequence, long timestamp) {
        JsonObject root = new JsonObject();
        root.addProperty("event_type", EVENT_TYPE);
        root.addProperty("version", VERSION);
        root.addProperty("event_id", eventId);
        root.addProperty("timestamp", timestamp);

        JsonObject job = new JsonObject();
        job.addProperty("full_name", run.getParent().getFullName());
        job.addProperty("name", run.getParent().getName());
        root.add("job", job);

        JsonObject build = new JsonObject();
        build.addProperty("number", run.getNumber());
        build.addProperty("full_url", absoluteUrl(run));
        root.add("build", build);

        JsonObject stage = new JsonObject();
        stage.addProperty("node_id", observation.getNodeId());
        stage.addProperty("name", observation.getName());
        stage.addProperty("status", observation.getStatus().name());
        stage.addProperty("sequence", sequence);
        root.add("stage", stage);
        return root;
    }

    static String absoluteUrl(WorkflowRun run) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        String root = jenkins != null ? jenkins.getRootUrl() : null;
        if (root == null || root.isEmpty()) {
            return run.getUrl();
        }
        return root + run.getUrl();
    }
}
