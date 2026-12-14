package io.jenkins.plugins.worktile.sync;

import hudson.AbortException;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.WTLogger;
import io.jenkins.plugins.worktile.model.WTBuildEntity;
import io.jenkins.plugins.worktile.service.WTRestService;

/**
 * Orchestrates build payload creation and idempotent sync to PingCode.
 * WT*/PC* notifiers and pipeline steps delegate here.
 */
public final class BuildSync {

    private BuildSync() {
    }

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
            ProductBrand brand)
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
        String productLabel = brand.label();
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
