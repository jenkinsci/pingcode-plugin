package io.jenkins.plugins.worktile.sync;

import io.jenkins.plugins.worktile.model.WTRestException;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DeploySyncTest {

    @Test
    public void shouldAbortSkipsEnvironmentAlreadyExists() {
        assertFalse(DeploySync.shouldAbort(new WTRestException("100105", "exists")));
        assertTrue(DeploySync.shouldAbort(new WTRestException("100001", "other")));
        assertTrue(DeploySync.shouldAbort(new RuntimeException("boom")));
    }
}
