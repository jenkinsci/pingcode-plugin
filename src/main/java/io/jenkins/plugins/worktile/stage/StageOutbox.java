package io.jenkins.plugins.worktile.stage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import hudson.EnvVars;
import hudson.model.TaskListener;
import io.jenkins.plugins.worktile.webhook.JobEventWebhookEndpoint;
import io.jenkins.plugins.worktile.webhook.JobEventWebhookProperty;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import jenkins.model.Jenkins;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;

/** Persists per-subscription stage events and delivers them serially with bounded retry. */
public final class StageOutbox {
    public static final long RETRY_WINDOW_MS = TimeUnit.HOURS.toMillis(24);

    private static final Logger LOGGER = Logger.getLogger(StageOutbox.class.getName());
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final String STORE_FILE = "pingcode-stage-outbox.json";
    private static final ConcurrentHashMap<String, Store> MEMORY = new ConcurrentHashMap<String, Store>();
    private static final ExecutorService SENDER = Executors.newSingleThreadExecutor();

    private StageOutbox() {}

    public static void enqueue(WorkflowRun run, StageObservation observation) {
        if (run == null || observation == null || observation.getStatus() == null) {
            return;
        }
        List<JobEventWebhookEndpoint> endpoints = stageEndpoints(run);
        if (endpoints.isEmpty()) {
            return;
        }
        String branch = branchName(run);
        synchronized (lockFor(run)) {
            Store store = load(run);
            boolean changed = false;
            for (JobEventWebhookEndpoint endpoint : endpoints) {
                if (!endpoint.matchesBranch(branch)) {
                    continue;
                }
                String subscription = normalizeUrl(endpoint.getUrl());
                NodeState node = store.node(subscription, observation.getNodeId());
                String status = observation.getStatus().name();
                if (status.equals(node.lastStatus)) {
                    continue;
                }
                node.lastStatus = status;
                node.sequence = node.sequence + 1;
                Pending pending = new Pending();
                pending.url = expandUrl(run, endpoint.getUrl());
                pending.timeoutMs = endpoint.getTimeoutMs();
                pending.eventId = UUID.randomUUID().toString();
                pending.createdAt = System.currentTimeMillis();
                pending.nextAttemptAt = pending.createdAt;
                pending.payload = GSON.toJson(StageEvent.create(
                        run, observation, pending.eventId, node.sequence, pending.createdAt));
                store.pending.add(pending);
                changed = true;
            }
            if (changed) {
                save(run, store);
            }
        }
        drain(run);
    }

    public static void replay(WorkflowRun run) {
        if (run == null) {
            return;
        }
        drain(run);
    }

    public static void recheck(WorkflowRun run) {
        if (run == null) {
            return;
        }
        for (StageObservation observation : StageStatusResolver.observeActive(run)) {
            enqueue(run, observation);
        }
    }

    public static void resetForTests() {
        MEMORY.clear();
    }

    public static void resetMemoryForTests() {
        MEMORY.clear();
    }

    static List<JobEventWebhookEndpoint> stageEndpoints(WorkflowRun run) {
        JobEventWebhookProperty property = JobEventWebhookProperty.of(run.getParent());
        if (property == null) {
            return java.util.Collections.emptyList();
        }
        List<JobEventWebhookEndpoint> endpoints = new ArrayList<JobEventWebhookEndpoint>();
        for (JobEventWebhookEndpoint endpoint : property.getEndpoints()) {
            if (endpoint != null && endpoint.isConfigured() && endpoint.matchesStageEvent()) {
                endpoints.add(endpoint);
            }
        }
        return endpoints;
    }

    private static void drain(final WorkflowRun run) {
        SENDER.execute(new Runnable() {
            public void run() {
                sendPending(run);
            }
        });
    }

    private static void sendPending(WorkflowRun run) {
        synchronized (lockFor(run)) {
            Store store = load(run);
            long now = System.currentTimeMillis();
            boolean dirty = false;
            Iterator<Pending> iterator = store.pending.iterator();
            while (iterator.hasNext()) {
                Pending pending = iterator.next();
                if (pending.nextAttemptAt > now) {
                    continue;
                }
                if (now - pending.createdAt > RETRY_WINDOW_MS) {
                    LOGGER.warning("Dropping stage event after retry window: " + pending.eventId);
                    iterator.remove();
                    dirty = true;
                    continue;
                }
                try {
                    int code = post(pending);
                    if (code >= 200 && code < 300) {
                        iterator.remove();
                        dirty = true;
                    } else if (code == 429 || code >= 500 || code < 0) {
                        pending.attempts++;
                        pending.nextAttemptAt = now + backoffMs(pending.attempts);
                        dirty = true;
                        break;
                    } else {
                        LOGGER.warning("Permanent stage webhook failure HTTP " + code + " for " + redact(pending.url));
                        iterator.remove();
                        dirty = true;
                    }
                } catch (IOException ex) {
                    pending.attempts++;
                    pending.nextAttemptAt = now + backoffMs(pending.attempts);
                    dirty = true;
                    LOGGER.log(Level.INFO, "Stage webhook retry scheduled for " + redact(pending.url), ex);
                    break;
                }
            }
            if (dirty) {
                save(run, store);
            }
            scheduleRetry(run, store);
        }
    }

    private static void scheduleRetry(final WorkflowRun run, Store store) {
        long next = Long.MAX_VALUE;
        long now = System.currentTimeMillis();
        for (Pending pending : store.pending) {
            if (pending.nextAttemptAt < next) {
                next = pending.nextAttemptAt;
            }
        }
        if (next == Long.MAX_VALUE) {
            return;
        }
        final long delay = Math.max(50L, next - now);
        jenkins.util.Timer.get().schedule(new Runnable() {
            public void run() {
                drain(run);
            }
        }, delay, TimeUnit.MILLISECONDS);
    }

    private static int post(Pending pending) throws IOException {
        byte[] data = pending.payload.getBytes(StandardCharsets.UTF_8);
        URL target = new URL(pending.url);
        HttpURLConnection connection = (HttpURLConnection) target.openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
        connection.setFixedLengthStreamingMode(data.length);
        connection.setDoOutput(true);
        connection.setConnectTimeout(pending.timeoutMs);
        connection.setReadTimeout(pending.timeoutMs);
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(data);
            }
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    private static long backoffMs(int attempts) {
        long base = Long.getLong("pingcode.stage.retry.baseMs", 200L);
        long shift = Math.min(attempts, 6);
        return Math.min(TimeUnit.SECONDS.toMillis(30), base * (1L << shift));
    }

    private static Store load(WorkflowRun run) {
        String key = key(run);
        Store cached = MEMORY.get(key);
        if (cached != null) {
            return cached;
        }
        File file = storeFile(run);
        Store store = new Store();
        if (file.isFile()) {
            try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                Store parsed = GSON.fromJson(reader, Store.class);
                if (parsed != null) {
                    store = parsed;
                    store.normalize();
                }
            } catch (Exception ex) {
                LOGGER.log(Level.WARNING, "Unable to read stage outbox for " + run.getExternalizableId(), ex);
            }
        }
        MEMORY.put(key, store);
        return store;
    }

    private static void save(WorkflowRun run, Store store) {
        MEMORY.put(key(run), store);
        File file = storeFile(run);
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            LOGGER.log(Level.WARNING, "Unable to create stage outbox directory for " + run.getExternalizableId());
            return;
        }
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            GSON.toJson(store, writer);
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "Unable to persist stage outbox for " + run.getExternalizableId(), ex);
        }
    }

    private static File storeFile(WorkflowRun run) {
        return new File(run.getRootDir(), STORE_FILE);
    }

    private static Object lockFor(WorkflowRun run) {
        return key(run).intern();
    }

    private static String key(WorkflowRun run) {
        return run.getExternalizableId();
    }

    private static String branchName(WorkflowRun run) {
        try {
            EnvVars env = run.getEnvironment(TaskListener.NULL);
            String branch = env.get("BRANCH_NAME");
            if (branch == null || branch.isEmpty()) {
                branch = env.get("GIT_BRANCH");
            }
            return branch;
        } catch (IOException ex) {
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static String expandUrl(WorkflowRun run, String url) {
        try {
            return run.getEnvironment(TaskListener.NULL).expand(url);
        } catch (Exception ex) {
            return url;
        }
    }

    static String normalizeUrl(String url) {
        return url == null ? "" : url.trim();
    }

    static String redact(String url) {
        if (url == null) {
            return "";
        }
        int slash = url.lastIndexOf('/');
        if (slash < 0 || slash == url.length() - 1) {
            return url;
        }
        return url.substring(0, slash + 1) + "***";
    }

    static final class Store {
        Map<String, Map<String, NodeState>> subscriptions = new LinkedHashMap<String, Map<String, NodeState>>();
        List<Pending> pending = new ArrayList<Pending>();

        void normalize() {
            if (subscriptions == null) {
                subscriptions = new LinkedHashMap<String, Map<String, NodeState>>();
            }
            if (pending == null) {
                pending = new ArrayList<Pending>();
            }
        }

        NodeState node(String subscription, String nodeId) {
            Map<String, NodeState> nodes = subscriptions.get(subscription);
            if (nodes == null) {
                nodes = new LinkedHashMap<String, NodeState>();
                subscriptions.put(subscription, nodes);
            }
            NodeState state = nodes.get(nodeId);
            if (state == null) {
                state = new NodeState();
                nodes.put(nodeId, state);
            }
            return state;
        }
    }

    static final class NodeState {
        String lastStatus;
        int sequence;
    }

    static final class Pending {
        String url;
        int timeoutMs;
        String eventId;
        String payload;
        long createdAt;
        long nextAttemptAt;
        int attempts;
    }
}
