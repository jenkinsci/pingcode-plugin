package io.jenkins.plugins.worktile.service;

import hudson.AbortException;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.WTLogger;
import io.jenkins.plugins.worktile.model.WTBuildEntity;

/**
 * Shared create/update path for Freestyle and Pipeline build notifiers/steps.
 * WT* and PC* entry points keep their own UI/DSL bindings and delegate here.
 */
public final class BuildRecordSender {

    private BuildRecordSender() {
    }

    /**
     * @param productLabel log brand, e.g. {@code pingcode} or {@code worktile}
     * @param failOnError  when true, rethrow as {@link AbortException} after logging
     */
    public static void send(
            Run<?, ?> run,
            FilePath workspace,
            TaskListener listener,
            String status,
            String overviewPattern,
            String defaultSummary,
            String resultURL,
            String specifiedWorkItems,
            boolean failOnError,
            String productLabel)
            throws AbortException {
        WTLogger logger = new WTLogger(listener);
        WTBuildEntity entity = WTBuildEntity.from(
                run,
                workspace,
                listener,
                status,
                overviewPattern,
                defaultSummary,
                resultURL,
                specifiedWorkItems);
        WTRestService service = new WTRestService();
        logger.info("Will send data to " + productLabel + ": " + entity.toString());
        try {
            boolean updated = service.syncBuild(run, entity);
            logger.info(
                    updated
                            ? "Update " + productLabel + " build record successfully."
                            : "Create " + productLabel + " build record successfully.");
        } catch (Exception error) {
            logger.error(error.getMessage());
            if (failOnError) {
                throw new AbortException(error.getMessage());
            }
        }
    }
}
