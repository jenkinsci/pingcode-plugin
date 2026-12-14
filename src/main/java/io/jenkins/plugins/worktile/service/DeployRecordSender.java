package io.jenkins.plugins.worktile.service;

import hudson.AbortException;
import hudson.FilePath;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.WTLogger;
import io.jenkins.plugins.worktile.model.WTDeployEntity;
import io.jenkins.plugins.worktile.model.WTRestException;

/**
 * Shared deploy sync path for Freestyle and Pipeline notifiers/steps.
 * WT* and PC* entry points keep their own UI/DSL bindings and delegate here.
 */
public final class DeployRecordSender {

    private static final String ENV_EXISTS_CODE = "100105";

    private DeployRecordSender() {
    }

    /**
     * @param productLabel log brand, e.g. {@code pingcode} or {@code worktile}
     * @param failOnError  when true, abort on non-benign errors (Pipeline); Freestyle passes false
     */
    public static void send(
            Run<?, ?> run,
            FilePath workspace,
            TaskListener listener,
            String status,
            String releaseName,
            String releaseURL,
            String specifiedWorkItems,
            String environmentName,
            boolean tagged,
            boolean failOnError,
            String productLabel)
            throws AbortException {
        WTLogger logger = new WTLogger(listener);
        WTRestService service = new WTRestService();

        String envId = null;
        try {
            envId = service.ensureEnvironmentId(environmentName);
        } catch (Exception exception) {
            logger.error(exception.getMessage());
            if (failOnError && shouldAbort(exception)) {
                throw new AbortException(exception.getMessage());
            }
        }

        WTDeployEntity entity = WTDeployEntity.from(
                run,
                workspace,
                listener,
                status,
                releaseName,
                releaseURL,
                specifiedWorkItems,
                envId,
                tagged);
        logger.info("Will send data to " + productLabel + ": " + entity.toString());
        try {
            boolean updated = service.syncDeploy(run, entity);
            logger.info(
                    updated
                            ? "Update " + productLabel + " deploy record successfully."
                            : "Create " + productLabel + " deploy record successfully.");
        } catch (Exception exception) {
            logger.error(exception.getMessage());
            if (failOnError) {
                throw new AbortException(exception.getMessage());
            }
        }
    }

    private static boolean shouldAbort(Exception exception) {
        if (exception instanceof WTRestException) {
            return !ENV_EXISTS_CODE.equals(((WTRestException) exception).getCode());
        }
        return true;
    }
}
