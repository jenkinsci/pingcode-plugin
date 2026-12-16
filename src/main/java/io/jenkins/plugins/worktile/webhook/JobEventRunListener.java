package io.jenkins.plugins.worktile.webhook;

import hudson.Extension;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.listeners.RunListener;

import javax.annotation.Nonnull;

/**
 * Sends Notification-compatible job events to Job-configured webhooks on run lifecycle changes.
 */
@Extension
public class JobEventRunListener extends RunListener<Run<?, ?>> {

    public static final String PHASE_STARTED = "STARTED";
    public static final String PHASE_COMPLETED = "COMPLETED";
    public static final String PHASE_FINALIZED = "FINALIZED";

    @Override
    public void onStarted(Run<?, ?> run, TaskListener listener) {
        JobEventPusher.push(run, listener, PHASE_STARTED);
    }

    @Override
    public void onCompleted(Run<?, ?> run, @Nonnull TaskListener listener) {
        JobEventPusher.push(run, listener, PHASE_COMPLETED);
    }

    @Override
    public void onFinalized(Run<?, ?> run) {
        JobEventPusher.push(run, null, PHASE_FINALIZED);
    }
}
