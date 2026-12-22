package io.jenkins.plugins.worktile.stage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import hudson.model.queue.QueueTaskFuture;
import io.jenkins.plugins.worktile.webhook.JobEventWebhookEndpoint;
import io.jenkins.plugins.worktile.webhook.JobEventWebhookProperty;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.jenkinsci.plugins.workflow.support.steps.input.InputAction;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class StageOutboxTest {
    @Rule public JenkinsRule j = new JenkinsRule();

    private HttpServer server;
    private RecordingHandler stageHook;
    private RecordingHandler legacyHook;

    @Before public void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stageHook = new RecordingHandler();
        legacyHook = new RecordingHandler();
        server.createContext("/stage", stageHook);
        server.createContext("/legacy", legacyHook);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        StageOutbox.resetForTests();
    }

    @After public void stopServer() {
        if (server != null) server.stop(0);
        StageOutbox.resetForTests();
    }

    @Test public void restartReplayKeepsEventIdAndSequence() throws Exception {
        WorkflowJob job = pipeline("pause",
                "pipeline { agent any; stages { stage('ask') { steps { echo 'outbox-wait'; input 'ok' } } } }");
        subscribe(job, stageUrl(), "pipeline_stage");
        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(0);
        WorkflowRun run = future.waitForStart();
        j.waitForMessage("outbox-wait", run);
        waitForInput(run);
        JsonObject paused = waitForStageStatus("ask", "PAUSED_PENDING_INPUT");
        String eventId = paused.get("event_id").getAsString();
        int sequence = paused.getAsJsonObject("stage").get("sequence").getAsInt();
        assertTrue(sequence >= 2);

        stageHook.status = 500;
        run.getAction(InputAction.class).getExecutions().get(0).proceed(null);
        waitUntil(new Wait() { public boolean ok() { return stageHook.attempts > 0 && stageHook.status == 500; } }, 10);
        JsonObject pending = waitForStageStatus("ask", "IN_PROGRESS", sequence + 1);
        String pendingId = pending.get("event_id").getAsString();
        int before = stageHook.bodies.size();
        StageOutbox.resetMemoryForTests();
        stageHook.status = 200;
        StageOutbox.replay(run);
        JsonObject replay = waitForReplay(pendingId, before);
        assertEquals(pendingId, replay.get("event_id").getAsString());
        assertEquals(sequence + 1, replay.getAsJsonObject("stage").get("sequence").getAsInt());

        j.assertBuildStatusSuccess(future);
        waitForStageStatus("ask", "SUCCESS");
    }

    @Test public void unchangedStatusIsNotResent() throws Exception {
        WorkflowJob job = pipeline("sleep",
                "pipeline { agent any; stages { stage('build') { steps { echo 'hold'; sleep 8 } } } }");
        subscribe(job, stageUrl(), "pipeline_stage");
        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(0);
        WorkflowRun run = future.waitForStart();
        j.waitForMessage("hold", run);
        waitForStageStatus("build", "IN_PROGRESS");
        int count = countStatus("build", "IN_PROGRESS");
        Thread.sleep(1500);
        StageOutbox.recheck(run);
        assertEquals(count, countStatus("build", "IN_PROGRESS"));
        j.assertBuildStatusSuccess(future);
        waitForStageStatus("build", "SUCCESS");
    }

    @Test public void retriesOn429ThenStopsOnPermanent4xx() throws Exception {
        stageHook.status = 429;
        WorkflowJob retryJob = pipeline("retry",
                "pipeline { agent any; stages { stage('ok') { steps { echo 'x' } } } }");
        subscribe(retryJob, stageUrl(), "pipeline_stage");
        retryJob.scheduleBuild2(0).get();
        waitUntil(new Wait() { public boolean ok() { return stageHook.attempts >= 2; } }, 10);
        stageHook.status = 200;
        waitForStageStatus("ok", "SUCCESS");

        stageHook.bodies.clear();
        stageHook.attempts = 0;
        stageHook.status = 400;
        WorkflowJob failJob = pipeline("perm",
                "pipeline { agent any; stages { stage('ok') { steps { echo 'x' } } } }");
        subscribe(failJob, stageUrl(), "pipeline_stage");
        failJob.scheduleBuild2(0).get();
        waitUntil(new Wait() { public boolean ok() { return stageHook.attempts >= 1; } }, 10);
        Thread.sleep(800);
        int attempts = stageHook.attempts;
        Thread.sleep(800);
        assertEquals(attempts, stageHook.attempts);
    }

    @Test public void stageSubscriptionDoesNotShareLegacyTraffic() throws Exception {
        WorkflowJob job = pipeline("split",
                "pipeline { agent any; stages { stage('ok') { steps { echo 'x' } } } }");
        subscribe(job, stageUrl(), "pipeline_stage", legacyUrl(), "all");
        j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        waitUntil(new Wait() { public boolean ok() { return !legacyHook.bodies.isEmpty(); } }, 10);
        waitForStageStatus("ok", "SUCCESS");
        for (String body : legacyHook.bodies) {
            assertFalse(body.contains("pipeline_stage_status_changed"));
            assertTrue(body.contains("\"phase\""));
        }
        for (String body : stageHook.bodies) {
            JsonObject json = new JsonParser().parse(body).getAsJsonObject();
            assertEquals("pipeline_stage_status_changed", json.get("event_type").getAsString());
            assertEquals(1, json.get("version").getAsInt());
            assertTrue(json.get("timestamp").getAsLong() > 0);
            assertEquals("split", json.getAsJsonObject("job").get("full_name").getAsString());
            assertFalse(json.getAsJsonObject("build").get("full_url").getAsString().isEmpty());
        }
    }

    @Test public void sanitizedV1FixturesCoverEightStatuses() throws Exception {
        for (String status : new String[] {
                "QUEUED", "IN_PROGRESS", "PAUSED_PENDING_INPUT", "SUCCESS",
                "FAILURE", "UNSTABLE", "ABORTED", "NOT_EXECUTED"}) {
            File file = new File("src/test/resources/stage/v1", status + ".json");
            assertTrue("missing fixture " + status, file.isFile());
            JsonObject json = new JsonParser().parse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("pipeline_stage_status_changed", json.get("event_type").getAsString());
            assertEquals(1, json.get("version").getAsInt());
            assertEquals(status, json.getAsJsonObject("stage").get("status").getAsString());
            assertFalse(json.toString().contains("127.0.0.1"));
        }
    }

    private WorkflowJob pipeline(String name, String script) throws Exception {
        WorkflowJob job = j.jenkins.createProject(WorkflowJob.class, name);
        job.setDefinition(new CpsFlowDefinition(script, true));
        return job;
    }

    private void subscribe(WorkflowJob job, String... eventAndUrl) throws Exception {
        List<JobEventWebhookEndpoint> endpoints = new ArrayList<JobEventWebhookEndpoint>();
        for (int i = 0; i < eventAndUrl.length; i += 2) {
            endpoints.add(new JobEventWebhookEndpoint(eventAndUrl[i + 1], eventAndUrl[i], 2000, 0, ".*"));
        }
        job.addProperty(new JobEventWebhookProperty(endpoints));
    }

    private String stageUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/stage";
    }

    private String legacyUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/legacy";
    }

    private JsonObject waitForStageStatus(String stage, String status) throws Exception {
        return waitForStageStatus(stage, status, -1);
    }

    private JsonObject waitForStageStatus(final String stage, final String status, final int sequence) throws Exception {
        final JsonObject[] found = new JsonObject[1];
        waitUntil(new Wait() {
            public boolean ok() {
                for (String body : snapshot(stageHook.bodies)) {
                    JsonObject json = new JsonParser().parse(body).getAsJsonObject();
                    if (!"pipeline_stage_status_changed".equals(json.get("event_type").getAsString())) continue;
                    JsonObject st = json.getAsJsonObject("stage");
                    if (stage.equals(st.get("name").getAsString()) && status.equals(st.get("status").getAsString())
                            && (sequence < 0 || st.get("sequence").getAsInt() == sequence)) {
                        found[0] = json;
                        return true;
                    }
                }
                return false;
            }
        }, 20);
        return found[0];
    }

    private JsonObject waitForReplay(final String eventId, final int previousSize) throws Exception {
        final JsonObject[] found = new JsonObject[1];
        waitUntil(new Wait() {
            public boolean ok() {
                List<String> bodies = snapshot(stageHook.bodies);
                if (bodies.size() <= previousSize) return false;
                for (int i = previousSize; i < bodies.size(); i++) {
                    JsonObject json = new JsonParser().parse(bodies.get(i)).getAsJsonObject();
                    if (eventId.equals(json.get("event_id").getAsString())) {
                        found[0] = json;
                        return true;
                    }
                }
                return false;
            }
        }, 10);
        return found[0];
    }

    private int countStatus(String stage, String status) {
        int count = 0;
        for (String body : snapshot(stageHook.bodies)) {
            JsonObject json = new JsonParser().parse(body).getAsJsonObject();
            JsonObject st = json.getAsJsonObject("stage");
            if (st != null && stage.equals(st.get("name").getAsString()) && status.equals(st.get("status").getAsString())) {
                count++;
            }
        }
        return count;
    }

    private void waitForInput(WorkflowRun run) throws Exception {
        waitUntil(new Wait() {
            public boolean ok() {
                try {
                    InputAction action = run.getAction(InputAction.class);
                    return action != null && !action.getExecutions().isEmpty();
                } catch (Exception e) {
                    return false;
                }
            }
        }, 15);
    }

    private static List<String> snapshot(List<String> bodies) {
        synchronized (bodies) {
            return new ArrayList<String>(bodies);
        }
    }

    private static void waitUntil(Wait wait, int seconds) throws Exception {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (wait.ok()) return;
            Thread.sleep(100);
        }
        fail("condition not reached");
    }

    private interface Wait { boolean ok(); }

    private static final class RecordingHandler implements HttpHandler {
        final List<String> bodies = Collections.synchronizedList(new ArrayList<String>());
        volatile int status = 200;
        volatile int attempts;

        public void handle(HttpExchange exchange) {
            attempts++;
            try {
                InputStream in = exchange.getRequestBody();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[1024];
                int n;
                while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
                bodies.add(new String(out.toByteArray(), StandardCharsets.UTF_8));
                exchange.sendResponseHeaders(status, -1);
            } catch (Exception ignored) {
            } finally {
                exchange.close();
            }
        }
    }
}
