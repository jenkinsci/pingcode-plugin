/**
 * Job event webhooks for PingCode Flow (and compatible receivers).
 *
 * <p>Each Flow Jenkins trigger element has its own webhook URL; configure one or more endpoints
 * on the Jenkins Job via {@link JobEventWebhookProperty}. {@link JobEventRunListener} posts
 * Notification-compatible JSON on QUEUED / STARTED / COMPLETED / FINALIZED.
 * Custom {@code build.status} values are posted via {@link JobEventPusher#pushCustom}.
 */
package io.jenkins.plugins.worktile.webhook;
