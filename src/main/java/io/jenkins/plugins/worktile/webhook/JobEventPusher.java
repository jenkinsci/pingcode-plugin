package io.jenkins.plugins.worktile.webhook;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hudson.model.Job;
import hudson.model.Result;
import hudson.model.Run;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.WTLogger;
import jenkins.model.Jenkins;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Posts job lifecycle events to every webhook configured on the Job.
 * Failures are logged only — they do not fail the Jenkins run.
 */
public final class JobEventPusher {
    private static final Logger LOGGER = Logger.getLogger(JobEventPusher.class.getName());
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Gson GSON =
            new GsonBuilder()
                    .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                    .create();

    private JobEventPusher() {
    }

    public static void push(Run<?, ?> run, TaskListener listener, String phase) {
        if (run == null) {
            return;
        }
        Job<?, ?> job = run.getParent();
        JobEventWebhookProperty property = JobEventWebhookProperty.of(job);
        if (property == null) {
            return;
        }
        List<JobEventWebhookEndpoint> endpoints = property.getEndpoints();
        if (endpoints.isEmpty()) {
            return;
        }

        JobEventPayload payload = buildPayload(run, phase);
        String json = GSON.toJson(payload);
        WTLogger wtLogger = listener != null ? new WTLogger(listener) : null;

        for (JobEventWebhookEndpoint endpoint : endpoints) {
            if (endpoint == null || !endpoint.isConfigured()) {
                continue;
            }
            try {
                post(endpoint, json);
                info(wtLogger, "Job event " + phase + " posted to " + endpoint.getUrl());
            } catch (Exception e) {
                String message =
                        "Failed to post job event " + phase + " to " + endpoint.getUrl() + ": " + e.getMessage();
                error(wtLogger, message);
                LOGGER.log(Level.WARNING, message, e);
            }
        }
    }

    static JobEventPayload buildPayload(Run<?, ?> run, String phase) {
        Job<?, ?> job = run.getParent();
        JobEventPayload payload = new JobEventPayload();
        payload.name = job.getFullName();
        payload.url = job.getUrl();

        JobEventPayload.Build build = new JobEventPayload.Build();
        build.number = run.getNumber();
        build.phase = phase;
        build.status = statusOf(run);
        build.url = run.getUrl();
        build.fullUrl = absoluteUrl(run);
        payload.build = build;
        return payload;
    }

    static String statusOf(Run<?, ?> run) {
        Result result = run.getResult();
        return result == null ? null : result.toString();
    }

    private static String absoluteUrl(Run<?, ?> run) {
        Jenkins jenkins = Jenkins.getInstanceOrNull();
        String root = jenkins != null ? jenkins.getRootUrl() : null;
        if (root == null || root.isEmpty()) {
            return run.getUrl();
        }
        return root + run.getUrl();
    }

    private static void post(JobEventWebhookEndpoint endpoint, String json) throws IOException {
        OkHttpClient client =
                new OkHttpClient.Builder()
                        .connectTimeout(endpoint.getTimeoutMs(), TimeUnit.MILLISECONDS)
                        .readTimeout(endpoint.getTimeoutMs(), TimeUnit.MILLISECONDS)
                        .writeTimeout(endpoint.getTimeoutMs(), TimeUnit.MILLISECONDS)
                        .build();
        RequestBody body = RequestBody.create(json, JSON);
        Request request =
                new Request.Builder()
                        .url(endpoint.getUrl())
                        .header("Content-Type", "application/json")
                        .post(body)
                        .build();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String responseBody =
                        response.body() != null ? response.body().string() : "";
                throw new IOException(
                        "HTTP " + response.code() + (responseBody.isEmpty() ? "" : ": " + responseBody));
            }
        }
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
