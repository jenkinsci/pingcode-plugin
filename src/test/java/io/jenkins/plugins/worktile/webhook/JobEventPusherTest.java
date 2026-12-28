package io.jenkins.plugins.worktile.webhook;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import hudson.EnvVars;
import hudson.model.Job;
import hudson.model.Result;
import hudson.model.Run;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class JobEventPusherTest {

    private final Gson gson =
            new GsonBuilder()
                    .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                    .create();

    @Test
    public void endpointDefaults() {
        JobEventWebhookEndpoint endpoint =
                new JobEventWebhookEndpoint(
                        null, "https://hook.example/api/flow/w/jenkins/abc", null, null, null);
        assertEquals(JobEventWebhookEndpoint.DEFAULT_TIMEOUT_MS, endpoint.getTimeoutMs());
        assertEquals(JobEventWebhookEndpoint.DEFAULT_RETRIES, endpoint.getRetries());
        assertEquals(JobEventWebhookEndpoint.DEFAULT_EVENT, endpoint.getEvent());
        assertEquals(JobEventWebhookEndpoint.DEFAULT_BRANCH, endpoint.getBranch());
        assertTrue(endpoint.isConfigured());
    }

    @Test
    public void endpointRejectsBlankUrl() {
        assertFalse(new JobEventWebhookEndpoint("pipeline_stage", "  ", 1000, 0, ".*").isConfigured());
    }

    @Test
    public void onlyPipelineStageReceivesEvents() {
        JobEventWebhookEndpoint legacy =
                new JobEventWebhookEndpoint("all", "https://h.example/x", 1000, 0, ".*");
        assertFalse(legacy.matchesStageEvent());
        assertFalse(legacy.matchesPhase("QUEUED"));
        assertFalse(legacy.matchesPhase("STARTED"));
        assertFalse(legacy.matchesPhase("COMPLETED"));
        assertFalse(legacy.matchesPhase("FINALIZED"));

        JobEventWebhookEndpoint started =
                new JobEventWebhookEndpoint("started", "https://h.example/x", 1000, 0, ".*");
        assertFalse(started.matchesStageEvent());
        assertFalse(started.matchesPhase("STARTED"));

        JobEventWebhookEndpoint stage =
                new JobEventWebhookEndpoint("pipeline_stage", "https://h.example/x", 1000, 0, ".*");
        assertTrue(stage.matchesStageEvent());
        assertFalse(stage.matchesPhase("QUEUED"));
        assertFalse(stage.matchesPhase("STARTED"));
        assertFalse(stage.matchesPhase("COMPLETED"));
        assertFalse(stage.matchesPhase("FINALIZED"));
    }

    @Test
    public void eventDropdownOnlyHasPipelineStage() {
        hudson.util.ListBoxModel model =
                new JobEventWebhookEndpoint.DescriptorImpl().doFillEventItems();
        assertEquals(1, model.size());
        assertEquals("Pipeline Stage", model.get(0).name);
        assertEquals(JobEventWebhookEndpoint.STAGE_EVENT, model.get(0).value);
    }

    @Test
    public void matchesBranchRegex() {
        JobEventWebhookEndpoint mainOnly =
                new JobEventWebhookEndpoint("pipeline_stage", "https://h.example/x", 1000, 0, "main");
        assertTrue(mainOnly.matchesBranch("main"));
        assertTrue(mainOnly.matchesBranch("origin/main"));
        assertFalse(mainOnly.matchesBranch("feature/x"));
        assertTrue(mainOnly.matchesBranch(null)); // freestyle / no SCM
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
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void buildPayloadMatchesNotificationShape() {
        Job job = mock(Job.class);
        doReturn("asgard").when(job).getName();
        doReturn("asgard").when(job).getDisplayName();
        // Job#getUrl is final; JobEventPusher.jobUrl falls back when parent is null.

        Run run = mock(Run.class);
        doReturn(job).when(run).getParent();
        when(run.getNumber()).thenReturn(18);
        when(run.getQueueId()).thenReturn(42L);
        when(run.getDuration()).thenReturn(1200L);
        when(run.getResult()).thenReturn(Result.SUCCESS);
        doReturn("job/asgard/18/").when(run).getUrl();
        when(run.getAction(hudson.model.ParametersAction.class)).thenReturn(null);

        EnvVars env = new EnvVars();
        env.put("GIT_URL", "https://github.com/example/asgard.git");
        env.put("GIT_BRANCH", "origin/master");
        env.put("GIT_COMMIT", "c6d86dc654b12425e706bcf951adfe5a8627a517");

        JobEventPayload payload =
                JobEventPusher.buildPayload(run, "COMPLETED", env, 1700000000000L);
        String json = gson.toJson(payload);

        assertEquals("asgard", payload.getName());
        assertEquals("job/asgard/", payload.getUrl());
        assertNotNull(payload.getBuild().getScm());
        assertEquals("origin/master", payload.getBuild().getScm().getBranch());
        assertTrue(json.contains("\"full_url\""));
        assertTrue(json.contains("\"phase\":\"COMPLETED\""));
        assertTrue(json.contains("\"status\":\"SUCCESS\""));
        assertTrue(json.contains("\"number\":18"));
        assertTrue(json.contains("\"scm\""));
        assertTrue(json.contains("\"branch\":\"origin/master\""));
        assertTrue(json.contains("\"display_name\""));
        assertTrue(json.contains("\"queue_id\""));
    }

    @Test
    public void payloadSerializesNotificationCompatibleFields() {
        JobEventPayload payload = new JobEventPayload();
        payload.setName("demo-job");
        payload.setUrl("job/demo-job/");
        JobEventPayload.Build build = new JobEventPayload.Build();
        build.setNumber(18);
        build.setPhase("COMPLETED");
        build.setStatus("SUCCESS");
        build.setUrl("job/demo-job/18/");
        build.setFullUrl("http://localhost:8080/job/demo-job/18/");
        JobEventPayload.Scm scm = new JobEventPayload.Scm();
        scm.setBranch("origin/main");
        build.setScm(scm);
        payload.setBuild(build);

        String json = gson.toJson(payload);
        assertTrue(json.contains("\"full_url\""));
        assertTrue(json.contains("\"phase\":\"COMPLETED\""));
        assertTrue(json.contains("\"status\":\"SUCCESS\""));
        assertTrue(json.contains("\"number\":18"));
        assertTrue(json.contains("\"scm\""));
    }

    @Test
    public void normalizePhaseDefaultsAndRejectsUnknown() {
        assertEquals(JobEventPusher.PHASE_NONE, JobEventPusher.normalizePhase(null));
        assertEquals(JobEventPusher.PHASE_NONE, JobEventPusher.normalizePhase("  "));
        assertEquals("COMPLETED", JobEventPusher.normalizePhase("completed"));
        try {
            JobEventPusher.normalizePhase("deploying");
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("deploying"));
        }
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void buildPayloadAllowsCustomStatusAndNotes() {
        Job job = mock(Job.class);
        doReturn("asgard").when(job).getName();
        doReturn("asgard").when(job).getDisplayName();

        Run run = mock(Run.class);
        doReturn(job).when(run).getParent();
        when(run.getNumber()).thenReturn(18);
        when(run.getQueueId()).thenReturn(42L);
        when(run.getDuration()).thenReturn(0L);
        when(run.getResult()).thenReturn(Result.SUCCESS);
        doReturn("job/asgard/18/").when(run).getUrl();
        when(run.getAction(hudson.model.ParametersAction.class)).thenReturn(null);

        JobEventPayload payload =
                JobEventPusher.buildPayload(
                        run,
                        JobEventPusher.PHASE_NONE,
                        new EnvVars(),
                        1700000000000L,
                        "waiting_approval",
                        "need review");
        String json = gson.toJson(payload);

        assertEquals("waiting_approval", payload.getBuild().getStatus());
        assertEquals("need review", payload.getBuild().getNotes());
        assertEquals(JobEventPusher.PHASE_NONE, payload.getBuild().getPhase());
        assertTrue(json.contains("\"status\":\"waiting_approval\""));
        assertTrue(json.contains("\"notes\":\"need review\""));
        assertTrue(json.contains("\"phase\":\"NONE\""));
    }
}
