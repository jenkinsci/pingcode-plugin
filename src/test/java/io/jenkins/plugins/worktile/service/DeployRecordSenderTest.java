package io.jenkins.plugins.worktile.service;

import io.jenkins.plugins.worktile.model.WTRestException;
import org.junit.Test;

import java.lang.reflect.Method;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DeployRecordSenderTest {

    @Test
    public void shouldAbortSkipsEnvironmentAlreadyExists() throws Exception {
        Method method = DeployRecordSender.class.getDeclaredMethod("shouldAbort", Exception.class);
        method.setAccessible(true);

        assertFalse((Boolean) method.invoke(null, new WTRestException("100105", "exists")));
        assertTrue((Boolean) method.invoke(null, new WTRestException("100001", "other")));
        assertTrue((Boolean) method.invoke(null, new RuntimeException("boom")));
    }
}
