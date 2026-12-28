package io.jenkins.plugins.worktile.webhook;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hudson.EnvVars;
import hudson.model.Job;
import hudson.model.ParameterValue;
import hudson.model.ParametersAction;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.WTLogger;
import jenkins.model.Jenkins;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Posts job lifecycle events to every webhook configured on the Job.
 * Payload and HTTP behavior mirror the Jenkins Notification plugin so PingCode Flow
 * can consume the same webhook URLs.
 * Failures are logged only — they do not fail the Jenkins run (unless a step opts in).
 */
public final class JobEventPusher {
    private static final Logger LOGGER = Logger.getLogger(JobEventPusher.class.getName());
    private static final Gson GSON =
            new GsonBuilder()
                    .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                    .create();

    /** Notification-compatible verification / manual phase. */
    public static final String PHASE_NONE = "NONE";

    private JobEventPusher() {
    }

    public static void push(Run<?, ?> run, TaskListener listener, String phase) {
        push(run, listener, phase, System.currentTimeMillis());
    }

    public static void push(Run<?, ?> run, TaskListener listener, String phase, long timestamp) {
        deliver(run, listener, phase, timestamp, null, null, false);
    }

    /**
     * Manual / custom-status notify (Notification "manual" style): posts to all configured
     * endpoints (branch filter still applies; event filter is skipped).
     *
     * @param status required free-text {@code build.status} (may be a standard Result name)
     * @param phase  standard phase only; blank defaults to {@link #PHASE_NONE}
     * @param notes  optional {@code build.notes}
     * @return {@code false} when status was blank or every endpoint post failed
     */
    public static boolean pushCustom(
            Run<?, ?> run, TaskListener listener, String phase, String status, String notes) {
        String trimmedStatus = emptyToNull(status);
        if (trimmedStatus == null) {
            WTLogger wtLogger = listener != null ? new WTLogger(listener) : null;
            error(wtLogger, "Custom job event skipped: status is required");
            return false;
        }
        String normalizedPhase = normalizePhase(phase);
        return deliver(
                run, listener, normalizedPhase, System.currentTimeMillis(), trimmedStatus, notes, true);
    }

    /**
     * @param manual when true, skip endpoint event filter (like Notification manual notify)
     * @return true if at least one endpoint was posted successfully, or there was nothing to post
     *     because property/endpoints were absent; false if status-required path failed all posts
     */
    private static boolean deliver(
            Run<?, ?> run,
            TaskListener listener,
            String phase,
            long timestamp,
            String statusOverride,
            String notes,
            boolean manual) {
        if (run == null) {
            return false;
        }
        Job<?, ?> job = run.getParent();
        JobEventWebhookProperty property = JobEventWebhookProperty.of(job);
        if (property == null) {
            if (manual) {
                WTLogger wtLogger = listener != null ? new WTLogger(listener) : null;
                error(wtLogger, "Custom job event skipped: configure PingCode Job event webhooks on this Job");
            }
            return !manual;
        }
        List<JobEventWebhookEndpoint> endpoints = property.getEndpoints();
        if (endpoints.isEmpty()) {
            if (manual) {
                WTLogger wtLogger = listener != null ? new WTLogger(listener) : null;
                error(wtLogger, "Custom job event skipped: no webhook endpoints configured");
            }
            return !manual;
        }

        TaskListener envListener = listener != null ? listener : TaskListener.NULL;
        EnvVars environment = safeEnvironment(run, envListener);
        String branchName = resolveBranch(environment);
        String expandedNotes = notes;
        if (expandedNotes != null && environment != null) {
            expandedNotes = environment.expand(expandedNotes);
        }
        String expandedStatus = statusOverride;
        if (expandedStatus != null && environment != null) {
            expandedStatus = environment.expand(expandedStatus);
        }
        JobEventPayload payload =
                buildPayload(run, phase, environment, timestamp, expandedStatus, expandedNotes);
        String json = GSON.toJson(payload);
        WTLogger wtLogger = listener != null ? new WTLogger(listener) : null;

        int attempted = 0;
        int succeeded = 0;
        for (JobEventWebhookEndpoint endpoint : endpoints) {
            if (endpoint == null || !endpoint.isConfigured()) {
                continue;
            }
            if (endpoint.matchesStageEvent()) {
                continue;
            }
            if (!manual && !endpoint.matchesPhase(phase)) {
                info(wtLogger,
                        "Skip job event " + phase + " for " + endpoint.getUrl()
                                + ": endpoint event filter is '" + endpoint.getEvent() + "'");
                continue;
            }
            if (!endpoint.matchesBranch(branchName)) {
                info(wtLogger,
                        "Skip job event " + phase + " for " + endpoint.getUrl()
                                + ": branch '" + branchName + "' does not match '" + endpoint.getBranch() + "'");
                continue;
            }
            String expandedUrl = expandUrl(endpoint.getUrl(), environment);
            if (expandedUrl == null || expandedUrl.isEmpty() || expandedUrl.contains("$")) {
                error(wtLogger, "Skip job event webhook: URL unresolved or empty: " + endpoint.getUrl());
                continue;
            }
            attempted++;
            try {
                postWithRetries(endpoint, expandedUrl, json);
                succeeded++;
                info(wtLogger,
                        "Job event " + phase
                                + (expandedStatus != null ? " status=" + expandedStatus : "")
                                + " posted to " + expandedUrl);
            } catch (Exception e) {
                String message =
                        "Failed to post job event " + phase + " to " + expandedUrl + ": " + e.getMessage();
                error(wtLogger, message);
                LOGGER.log(Level.WARNING, message, e);
            }
        }
        if (!manual) {
            return true;
        }
        return attempted == 0 || succeeded > 0;
    }

    static JobEventPayload buildPayload(
            Run<?, ?> run, String phase, EnvVars environment, long timestamp) {
        return buildPayload(run, phase, environment, timestamp, null, null);
    }

    static JobEventPayload buildPayload(
            Run<?, ?> run,
            String phase,
            EnvVars environment,
            long timestamp,
            String statusOverride,
            String notes) {
        Job<?, ?> job = run.getParent();
        JobEventPayload payload = new JobEventPayload();
        // Notification uses job.getName(), not getFullName()
        payload.setName(job.getName());
        payload.setDisplayName(job.getDisplayName());
        payload.setUrl(jobUrl(job));

        JobEventPayload.Build build = new JobEventPayload.Build();
        build.setNumber(run.getNumber());
        build.setQueueId(run.getQueueId());
        build.setTimestamp(timestamp);
        build.setDuration(run.getDuration());
        build.setPhase(phase);
        build.setStatus(statusOverride != null ? statusOverride : statusOf(run));
        build.setUrl(run.getUrl());
        build.setFullUrl(absoluteUrl(run));
        build.setNotes(emptyToNull(notes));
        build.setScm(buildScm(environment));
        build.setParameters(buildParameters(run));
        payload.setBuild(build);
        return payload;
    }

    /**
     * Restrict phase to Notification-compatible values; blank becomes {@link #PHASE_NONE}.
     */
    public static String normalizePhase(String phase) {
        String trimmed = emptyToNull(phase);
        if (trimmed == null) {
            return PHASE_NONE;
        }
        String upper = trimmed.toUpperCase();
        if (JobEventRunListener.PHASE_QUEUED.equals(upper)
                || JobEventRunListener.PHASE_STARTED.equals(upper)
                || JobEventRunListener.PHASE_COMPLETED.equals(upper)
                || JobEventRunListener.PHASE_FINALIZED.equals(upper)
                || PHASE_NONE.equals(upper)) {
            return upper;
        }
        throw new IllegalArgumentException(
                "phase must be one of QUEUED, STARTED, COMPLETED, FINALIZED, NONE; got: " + phase);
    }

    static JobEventPayload.Scm buildScm(EnvVars environment) {
        JobEventPayload.Scm scm = new JobEventPayload.Scm();
        if (environment == null) {
            return scm;
        }
        scm.setUrl(emptyToNull(environment.get("GIT_URL")));
        String branch = emptyToNull(environment.get("GIT_BRANCH"));
        if (branch == null) {
            branch = emptyToNull(environment.get("BRANCH_NAME"));
        }
        scm.setBranch(branch);
        scm.setCommit(emptyToNull(environment.get("GIT_COMMIT")));
        return scm;
    }

    static Map<String, String> buildParameters(Run<?, ?> run) {
        ParametersAction paramsAction = run.getAction(ParametersAction.class);
        if (paramsAction == null) {
            return null;
        }
        EnvVars env = new EnvVars();
        for (ParameterValue value : paramsAction.getParameters()) {
            if (value != null && !value.isSensitive()) {
                value.buildEnvironment(run, env);
            }
        }
        if (env.isEmpty()) {
            return null;
        }
        return new HashMap<String, String>(env);
    }

    static String statusOf(Run<?, ?> run) {
        Result result = run.getResult();
        return result == null ? null : result.toString();
    }

    static String resolveBranch(EnvVars environment) {
        if (environment == null) {
            return null;
        }
        String branch = emptyToNull(environment.get("BRANCH_NAME"));
        if (branch == null) {
            branch = emptyToNull(environment.get("GIT_BRANCH"));
        }
        return branch;
    }

    private static EnvVars safeEnvironment(Run<?, ?> run, TaskListener listener) {
        try {
            return run.getEnvironment(listener);
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Unable to resolve environment for job event webhook", e);
            return new EnvVars();
        }
    }

    private static String expandUrl(String url, EnvVars environment) {
        if (url == null) {
            return null;
        }
        if (environment == null) {
            return url;
        }
        return environment.expand(url);
    }

    /**
     * {@link Job#getUrl()} is final and requires a parent ItemGroup. Unit tests mock Job without a
     * parent; fall back to a Notification-shaped relative path from the job name.
     */
    static String jobUrl(Job<?, ?> job) {
        try {
            String url = job.getUrl();
            if (url != null && !url.isEmpty()) {
                return url;
            }
        } catch (NullPointerException ignored) {
            // Mocked Job instances used in unit tests have no parent ItemGroup.
        }
        String name = job.getName();
        return name == null || name.isEmpty() ? "" : "job/" + name + "/";
    }

    private static String absoluteUrl(Run<?, ?> run) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        String root = jenkins != null ? jenkins.getRootUrl() : null;
        if (root == null || root.isEmpty()) {
            return run.getUrl();
        }
        return root + run.getUrl();
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void postWithRetries(JobEventWebhookEndpoint endpoint, String url, String json)
            throws IOException {
        int attempts = endpoint.getRetries() + 1;
        IOException last = null;
        for (int i = 0; i < attempts; i++) {
            try {
                post(endpoint, url, json);
                return;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Webhook POST failed");
    }

    /**
     * Deliver JSON like Notification's HTTP protocol: HttpURLConnection, Jenkins proxy,
     * {@code application/json;charset=UTF-8}, follow HTTP 307. Response status is ignored
     * (Notification does the same) so delivery matches what Flow already accepts.
     */
    private static void post(JobEventWebhookEndpoint endpoint, String url, String json)
            throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        URL targetUrl = new URL(url);
        if (!targetUrl.getProtocol().startsWith("http")) {
            throw new IllegalArgumentException("Not an http(s) url: " + url);
        }

        Proxy proxy = resolveProxy(targetUrl.getHost());
        HttpURLConnection connection = (HttpURLConnection) targetUrl.openConnection(proxy);
        connection.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
        connection.setFixedLengthStreamingMode(data.length);
        connection.setDoInput(true);
        connection.setDoOutput(true);
        connection.setConnectTimeout(endpoint.getTimeoutMs());
        connection.setReadTimeout(endpoint.getTimeoutMs());
        connection.connect();
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(data);
                output.flush();
            }
            int code = connection.getResponseCode();
            // Mirror Notification: follow temporary redirect manually (streaming mode).
            if (code == 307) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location != null && !location.isEmpty()) {
                    post(endpoint, location, json);
                }
                return;
            }
            if (code < 200 || code >= 300) {
                LOGGER.log(
                        Level.INFO,
                        "Job event webhook {0} returned HTTP {1}",
                        new Object[] {url, code});
            }
        } finally {
            connection.disconnect();
        }
    }

    private static Proxy resolveProxy(String host) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        if (jenkins != null && jenkins.proxy != null) {
            return jenkins.proxy.createProxy(host);
        }
        String httpProxyUrl = System.getenv("http_proxy");
        if (httpProxyUrl != null && !httpProxyUrl.isEmpty()) {
            try {
                URL proxyUrl = new URL(httpProxyUrl);
                int port = proxyUrl.getPort() > 0 ? proxyUrl.getPort() : 80;
                return new Proxy(Proxy.Type.HTTP, new InetSocketAddress(proxyUrl.getHost(), port));
            } catch (Exception e) {
                LOGGER.log(Level.FINE, "Ignoring invalid http_proxy", e);
            }
        }
        return Proxy.NO_PROXY;
    }

    private static void info(WTLogger wtLogger, String message) {
        if (wtLogger != null) {
            wtLogger.info(message);
        } else {
            LOGGER.info(message);
        }
    }

    private static void error(WTLogger wtLogger, String message) {
        if (wtLogger != null) {
            wtLogger.error(message);
        } else {
            LOGGER.warning(message);
        }
    }
}
