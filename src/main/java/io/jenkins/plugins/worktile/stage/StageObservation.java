package io.jenkins.plugins.worktile.stage;

import org.jenkinsci.plugins.workflow.pipelinegraphanalysis.GenericStatus;

/** One observed top-level stage identity and status. */
public final class StageObservation {
    private final String nodeId;
    private final String name;
    private final GenericStatus status;

    public StageObservation(String nodeId, String name, GenericStatus status) {
        this.nodeId = nodeId;
        this.name = name;
        this.status = status;
    }

    public String getNodeId() {
        return nodeId;
    }

    public String getName() {
        return name;
    }

    public GenericStatus getStatus() {
        return status;
    }
}
