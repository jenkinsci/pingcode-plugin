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
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.Executors;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class StageAcceptanceTest {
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

    @Test public void deployBeforeArchive() throws Exception {
        WorkflowJob job = pipelineFromAcceptanceFile("Athena-Backend");
        assertEquals(Arrays.asList("编译", "生产部署", "归档"), StageDefinitions.names(job));
        subscribe(job, stageUrl(), "pipeline_stage", legacyUrl(), "all");

        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(0);
        WorkflowRun run = future.waitForStart();
        JsonObject deploySuccess = waitForStageStatus("生产部署", "SUCCESS");
        long deploySuccessAt = deploySuccess.get("timestamp").getAsLong();
        assertEquals(1, deploySuccess.get("version").getAsInt());
        assertEquals("pipeline_stage_status_changed", deploySuccess.get("event_type").getAsString());
        assertEquals("Athena-Backend", deploySuccess.getAsJsonObject("job").get("full_name").getAsString());
        assertFalse(deploySuccess.get("event_id").getAsString().isEmpty());

        j.waitForMessage("archive-start", run);
        long archiveStartedAt = System.currentTimeMillis();
        j.assertBuildStatusSuccess(future);
        j.waitForMessage("archive-done", run);
        long archiveCompletedAt = System.currentTimeMillis();

        assertTrue(deploySuccessAt < archiveCompletedAt);
        assertTrue(deploySuccessAt <= archiveStartedAt);
        assertEquals(1, countStatus("生产部署", "SUCCESS"));
        assertEquals(0, countStageNamed("branch"));
        for (String body : snapshot(legacyHook.bodies)) {
            assertFalse(body.contains("pipeline_stage_status_changed"));
        }
    }

    @Test public void anyStageEventsStayOnTheSelectedJob() throws Exception {
        WorkflowJob selected = pipeline("selected",
                "pipeline { agent any; stages { stage('fail') { steps { error 'x' } } } }");
        WorkflowJob other = pipeline("other",
                "pipeline { agent any; stages { stage('ok') { steps { echo 'y' } } } }");
        subscribe(selected, stageUrl(), "pipeline_stage");
        j.assertBuildStatus(hudson.model.Result.FAILURE, selected.scheduleBuild2(0));
        waitForStageStatus("fail", "FAILURE");
        j.assertBuildStatusSuccess(other.scheduleBuild2(0));
        Thread.sleep(800);
        for (String body : snapshot(stageHook.bodies)) {
            JsonObject json = new JsonParser().parse(body).getAsJsonObject();
            assertEquals("selected", json.getAsJsonObject("job").get("full_name").getAsString());
        }
    }

    @Test public void restartReplayKeepsTheSameEventId() throws Exception {
        WorkflowJob job = pipeline("replay",
                "pipeline { agent any; stages { stage('ask') { steps { echo 'accept-wait'; input 'ok' } } } }");
        subscribe(job, stageUrl(), "pipeline_stage");
        QueueTaskFuture<WorkflowRun> future = job.scheduleBuild2(0);
        WorkflowRun run = future.waitForStart();
        j.waitForMessage("accept-wait", run);
        waitForInput(run);
        JsonObject paused = waitForStageStatus("ask", "PAUSED_PENDING_INPUT");
        String eventId = paused.get("event_id").getAsString();
        int sequence = paused.getAsJsonObject("stage").get("sequence").getAsInt();
        assertTrue(sequence >= 2);

        int attemptsBefore = stageHook.attempts;
        stageHook.status = 500;
        proceed(run);
        waitUntil(new Wait() { public boolean ok() { return stageHook.attempts > attemptsBefore && stageHook.status == 500; } }, 10);
        JsonObject pending = waitForStageStatus("ask", "IN_PROGRESS", sequence + 1);
        String pendingId = pending.get("event_id").getAsString();
        int before = snapshot(stageHook.bodies).size();
        StageOutbox.resetMemoryForTests();
        stageHook.status = 200;
        StageOutbox.replay(run);
        JsonObject replay = waitForReplay(pendingId, before);
        assertEquals(pendingId, replay.get("event_id").getAsString());
        assertEquals(sequence + 1, replay.getAsJsonObject("stage").get("sequence").getAsInt());
        assertFalse(eventId.equals(pendingId));
        j.assertBuildStatusSuccess(future);
    }

    @Test public void parallelBranchesDoNotEmitTheirOwnEvents() throws Exception {
        WorkflowJob job = pipeline("parallel",
                "pipeline { agent any; stages { stage('outer') { parallel { stage('left') { steps { echo 'l' } }; stage('right') { steps { echo 'r' } } } } } }");
        subscribe(job, stageUrl(), "pipeline_stage");
        j.assertBuildStatusSuccess(job.scheduleBuild2(0));
        waitForStageStatus("outer", "SUCCESS");
        assertEquals(0, countStageNamed("left"));
        assertEquals(0, countStageNamed("right"));
        assertEquals(0, countStageNamed("branch"));
    }

    private WorkflowJob pipelineFromAcceptanceFile(String name) throws Exception {
        InputStream in = getClass().getResourceAsStream("/stage/acceptance/Jenkinsfile");
        if (in == null) fail("missing acceptance Jenkinsfile");
        Scanner scanner = new Scanner(in, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
        String script = scanner.hasNext() ? scanner.next() : "";
        scanner.close();
        return pipeline(name, script);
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
        }, 25);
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

    private int countStageNamed(String stage) {
        int count = 0;
        for (String body : snapshot(stageHook.bodies)) {
            JsonObject json = new JsonParser().parse(body).getAsJsonObject();
            JsonObject st = json.getAsJsonObject("stage");
            if (st != null && stage.equals(st.get("name").getAsString())) {
                count++;
            }
        }
        return count;
    }

    private void waitForInput(WorkflowRun run) throws Exception {
        waitUntil(new Wait() {
            public boolean ok() {
                try {
                    org.jenkinsci.plugins.workflow.support.steps.input.InputAction action =
                            run.getAction(org.jenkinsci.plugins.workflow.support.steps.input.InputAction.class);
                    return action != null && !action.getExecutions().isEmpty();
                } catch (Exception e) {
                    return false;
                }
            }
        }, 15);
    }

    private void proceed(WorkflowRun run) throws Exception {
        run.getAction(org.jenkinsci.plugins.workflow.support.steps.input.InputAction.class)
                .getExecutions().get(0).proceed(null);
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
