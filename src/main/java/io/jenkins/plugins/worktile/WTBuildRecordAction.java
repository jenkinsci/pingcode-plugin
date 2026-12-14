package io.jenkins.plugins.worktile;

import hudson.model.InvisibleAction;

import java.io.Serializable;

/**
 * Remembers the PingCode build record id already synced for a Jenkins {@link hudson.model.Run},
 * so later syncs update the same remote record instead of creating duplicates.
 */
public class WTBuildRecordAction extends InvisibleAction implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String buildId;

    public WTBuildRecordAction(String buildId) {
        this.buildId = buildId;
    }

    public String getBuildId() {
        return buildId;
    }
}
