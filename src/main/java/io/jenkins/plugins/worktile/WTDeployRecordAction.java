package io.jenkins.plugins.worktile;

import hudson.model.InvisibleAction;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;

/**
 * Remembers PingCode deploy record ids already synced for a Jenkins {@link hudson.model.Run},
 * keyed by environment id, so later syncs update the same remote records instead of creating
 * duplicates.
 */
public class WTDeployRecordAction extends InvisibleAction implements Serializable {
    private static final long serialVersionUID = 1L;

    private final Map<String, String> deployIdsByEnvId = new HashMap<String, String>();

    public String getDeployId(String envId) {
        if (envId == null) {
            return null;
        }
        return deployIdsByEnvId.get(envId);
    }

    public void putDeployId(String envId, String deployId) {
        if (envId == null || deployId == null) {
            return;
        }
        deployIdsByEnvId.put(envId, deployId);
    }
}
