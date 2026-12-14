package io.jenkins.plugins.worktile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WTDeployRecordActionTest {

    @Test
    public void storesDeployIdPerEnvironment() {
        WTDeployRecordAction action = new WTDeployRecordAction();
        action.putDeployId("env-1", "deploy-1");
        action.putDeployId("env-2", "deploy-2");

        assertEquals("deploy-1", action.getDeployId("env-1"));
        assertEquals("deploy-2", action.getDeployId("env-2"));
        assertNull(action.getDeployId(null));
        assertTrue(action instanceof hudson.model.InvisibleAction);
    }
}
