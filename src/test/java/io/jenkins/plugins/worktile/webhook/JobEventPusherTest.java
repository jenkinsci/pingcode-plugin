package io.jenkins.plugins.worktile.webhook;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hudson.model.Result;
import hudson.model.Run;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JobEventPusherTest {

    private final Gson gson =
            new GsonBuilder()
                    .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                    .create();

    @Test
    public void endpointDefaultsTimeout() {
        JobEventWebhookEndpoint endpoint =
                new JobEventWebhookEndpoint("https://hook.example/api/flow/w/jenkins/abc", null);
        assertEquals(JobEventWebhookEndpoint.DEFAULT_TIMEOUT_MS, endpoint.getTimeoutMs());
        assertTrue(endpoint.isConfigured());
    }

    @Test
    public void endpointRejectsBlankUrl() {
        assertFalse(new JobEventWebhookEndpoint("  ", 1000).isConfigured());
    }

    @Test
    public void statusOfUsesResultName() {
        Run<?, ?> run = mock(Run.class);
        when(run.getResult()).thenReturn(Result.SUCCESS);
        assertEquals("SUCCESS", JobEventPusher.statusOf(run));

        when(run.getResult()).thenReturn(null);
        assertNull(JobEventPusher.statusOf(run));
    }

    @Test
    public void payloadSerializesNotificationCompatibleFields() {
        JobEventPayload payload = new JobEventPayload();
        payload.name = "demo-job";
        payload.url = "job/demo-job/";
        JobEventPayload.Build build = new JobEventPayload.Build();
        build.number = 18;
        build.phase = "COMPLETED";
        build.status = "SUCCESS";
        build.url = "job/demo-job/18/";
        build.fullUrl = "http://localhost:8080/job/demo-job/18/";
        payload.build = build;

        String json = gson.toJson(payload);
        assertTrue(json.contains("\"full_url\""));
        assertTrue(json.contains("\"phase\":\"COMPLETED\""));
        assertTrue(json.contains("\"status\":\"SUCCESS\""));
        assertTrue(json.contains("\"number\":18"));
    }
}
