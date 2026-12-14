/**
 * Shared build/deploy sync engine used by WT* and PC* Freestyle/Pipeline facades.
 *
 * <p>Facades stay in {@code io.jenkins.plugins.worktile} / {@code ...pipeline} so Jenkins job
 * configuration class names and Jelly paths remain stable. Idempotent create/update lives here and
 * in {@link io.jenkins.plugins.worktile.service.WTRestService}.
 */
package io.jenkins.plugins.worktile.sync;
