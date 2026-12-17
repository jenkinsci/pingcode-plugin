package io.jenkins.plugins.worktile.webhook;

import hudson.Extension;
import hudson.model.Executor;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.listeners.RunListener;

import javax.annotation.Nonnull;

/**
 * Sends Notification-compatible job events to Job-configured webhooks on run lifecycle changes.
 *
 * <p>{@code QUEUED} is emitted at the start of {@link #onStarted} (same as the Notification plugin),
 * using the approximate queue-entry timestamp.
 */
@Extension
public class JobEventRunListener extends RunListener<Run<?, ?>> {

    public static final String PHASE_QUEUED = "QUEUED";
    public static final String PHASE_STARTED = "STARTED";
    public static final String PHASE_COMPLETED = "COMPLETED";
    public static final String PHASE_FINALIZED = "FINALIZED";

    @Override
    public void onStarted(Run<?, ?> run, TaskListener listener) {
        Executor executor = run.getExecutor();
        long queuedAt =
                executor != null
                        ? System.currentTimeMillis() - executor.getTimeSpentInQueue()
                        : 0L;
        // Notification posts QUEUED first (with NULL listener), then STARTED.
        JobEventPusher.push(run, TaskListener.NULL, PHASE_QUEUED, queuedAt);
        JobEventPusher.push(run, listener, PHASE_STARTED, run.getTimeInMillis());
    }

    @Override
    public void onCompleted(Run<?, ?> run, @Nonnull TaskListener listener) {
        JobEventPusher.push(run, listener, PHASE_COMPLETED, run.getTimeInMillis() + run.getDuration());
    }

    @Override
    public void onFinalized(Run<?, ?> run) {
        JobEventPusher.push(run, null, PHASE_FINALIZED, System.currentTimeMillis());
    }
}
