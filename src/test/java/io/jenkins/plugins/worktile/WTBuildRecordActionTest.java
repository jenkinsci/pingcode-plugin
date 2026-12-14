package io.jenkins.plugins.worktile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WTBuildRecordActionTest {

    @Test
    public void storesBuildId() {
        WTBuildRecordAction action = new WTBuildRecordAction("564587fe700d43b81b080765");
        assertEquals("564587fe700d43b81b080765", action.getBuildId());
        assertTrue(action instanceof hudson.model.InvisibleAction);
    }
}
