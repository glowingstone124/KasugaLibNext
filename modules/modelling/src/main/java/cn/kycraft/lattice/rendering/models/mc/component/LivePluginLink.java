package cn.kycraft.lattice.rendering.models.mc.component;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/**
 * HTTP client link from a singleplayer game client to the Blockbench plugin's local service.
 *
 * <p>All network traffic and JSON parsing execute on a daemon worker thread; listener callbacks
 * are dispatched through the supplied main-thread dispatcher. The link only carries connection
 * state and plugin events such as detach/active/publish. Publication marker polling and resource
 * reloading remain owned by {@link LiveModelSync}, so disconnect or plugin failure never stops
 * the local compatibility watcher.
 *
 * <p>Protocol endpoints are {@code POST /api/v1/connect}, long-poll
 * {@code GET /api/v1/events?connectionId=&since=&wait=}, {@code POST /api/v1/status} and
 * {@code POST /api/v1/disconnect}, all on {@code 127.0.0.1:<port>} with protocol version 1.
 */
public final class LivePluginLink {
    /** Protocol version exchanged in handshake, headers and mismatch responses. */
    public static final int PROTOCOL = 1;
    /** Default Blockbench plugin port. */
    public static final int DEFAULT_PORT = 48721;
    /** Lowest accepted port. */
    public static final int MIN_PORT = 1024;
    /** Highest accepted port. */
    public static final int MAX_PORT = 65535;
    /** Default long-poll wait advertised by the protocol. */
    public static final long DEFAULT_POLL_WAIT_MS = 10_000L;

    private static final Logger LOGGER = LoggerFactory.getLogger(LivePluginLink.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofMillis(2_000);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMillis(5_000);
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(15_000);
    private static final Duration DISCONNECT_TIMEOUT = Duration.ofMillis(1_000);
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final long[] DEFAULT_RETRY_BACKOFF_MS = {1_000L, 2_000L, 5_000L};

    /** Lifecycle state exposed for commands, status output and tests. */
    public enum State {
        /** No link has been started or it has been stopped. */
        DISABLED("未连接"),
        /** Handshake request is in progress. */
        CONNECTING("连接中"),
        /** Connected and this client is the active plugin connection. */
        CONNECTED_ACTIVE("已连接-活动"),
        /** Connected but another game client is active. */
        CONNECTED_INACTIVE("已连接-非活动"),
        /** Connection failed or was lost and will retry with backoff. */
        RETRYING("重试中");

        private final String displayName;

        State(String displayName) {
            this.displayName = displayName;
        }

        /**
         * Returns the Chinese status label used in command feedback.
         *
         * @return human-readable state label
         */
        public String displayName() {
            return displayName;
        }
    }

    /**
     * Immutable connection configuration for one {@code live start} session.
     *
     * @param port local plugin port, in [1024, 65535]
     * @param gameDir absolute Minecraft game directory
     * @param packDir absolute live pack directory equal to
     *                {@code gameDir/resourcepacks/lattice_live}
     * @param pid current game process id
     * @param sessionId unique session id generated for this live start
     * @param label optional player/world/window label, may be empty
     * @param latticeVersion optional mod version string
     */
    public record Config(
            int port,
            Path gameDir,
            Path packDir,
            long pid,
            String sessionId,
            String label,
            String latticeVersion
    ) {
        /**
         * Validates the port, path containment and string fields, normalizing absolute paths.
         *
         * @throws IllegalArgumentException if the port is out of range or {@code packDir} is not
         *                                  {@code gameDir/resourcepacks/lattice_live}
         * @throws NullPointerException if required fields are null
         */
        public Config {
            requireValidPort(port);
            Objects.requireNonNull(gameDir, "gameDir");
            Objects.requireNonNull(packDir, "packDir");
            if (!gameDir.isAbsolute() || !packDir.isAbsolute()) {
                throw new IllegalArgumentException("gameDir/packDir 必须是绝对路径");
            }
            gameDir = gameDir.normalize();
            packDir = packDir.normalize();
            validatePackDir(gameDir, packDir);
            Objects.requireNonNull(sessionId, "sessionId");
            if (sessionId.isBlank()) {
                throw new IllegalArgumentException("sessionId must not be blank");
            }
            label = label == null ? "" : label;
            latticeVersion = latticeVersion == null || latticeVersion.isBlank()
                    ? "unknown" : latticeVersion;
        }
    }

    /**
     * Status snapshot reported to {@code POST /api/v1/status}.
     *
     * @param playerInWorld whether the client currently has a player in a level
     * @param mounted whether the local live pack watcher is active
     * @param lastMarkerGeneration last observed marker generation, or null
     * @param completedReloads completed automatic reload count
     * @param lastError last readable sync error, or null
     */
    public record StatusReport(
            boolean playerInWorld,
            boolean mounted,
            @Nullable String lastMarkerGeneration,
            long completedReloads,
            @Nullable String lastError
    ) {
    }

    /** Receives link callbacks on the configured main-thread dispatcher. */
    public interface Listener {
        /**
         * Receives a readable chat notification.
         *
         * @param message Chinese message text
         */
        default void onChatMessage(String message) {
        }

        /**
         * Receives a publish hint from the plugin; the caller may trigger an immediate marker poll.
         *
         * @param resource published model resource id
         * @param generation published generation, or empty when absent
         */
        default void onPublish(String resource, String generation) {
        }

        /**
         * Receives link state transitions.
         *
         * @param state new state
         */
        default void onStateChanged(State state) {
        }
    }

    private final Config config;
    private final java.util.function.Supplier<StatusReport> statusSupplier;
    private final java.util.function.Consumer<Runnable> mainThread;
    private final Listener listener;
    private final long[] retryBackoffMillis;
    private final HttpClient http;
    private final Object lifecycleLock = new Object();

    private volatile boolean running;
    private volatile Thread worker;
    private volatile State state = State.DISABLED;
    private volatile boolean active;
    private volatile @Nullable String connectionId;
    private volatile @Nullable String pluginId;
    private volatile @Nullable String lastError;
    private volatile long pollWaitMs = DEFAULT_POLL_WAIT_MS;
    private volatile long lastSeq;

    /**
     * Creates a link in the disabled state. Call {@link #start()} to begin connecting.
     *
     * @param config connection configuration
     * @param statusSupplier supplies current local status for {@code /status} reports
     * @param mainThread dispatches listener callbacks on the client main thread
     * @param listener callback sink
     */
    public LivePluginLink(
            Config config,
            java.util.function.Supplier<StatusReport> statusSupplier,
            java.util.function.Consumer<Runnable> mainThread,
            Listener listener
    ) {
        this(config, statusSupplier, mainThread, listener, DEFAULT_RETRY_BACKOFF_MS.clone());
    }

    LivePluginLink(
            Config config,
            java.util.function.Supplier<StatusReport> statusSupplier,
            java.util.function.Consumer<Runnable> mainThread,
            Listener listener,
            long[] retryBackoffMillis
    ) {
        this.config = Objects.requireNonNull(config, "config");
        this.statusSupplier = Objects.requireNonNull(statusSupplier, "statusSupplier");
        this.mainThread = Objects.requireNonNull(mainThread, "mainThread");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.retryBackoffMillis = retryBackoffMillis.clone();
        if (this.retryBackoffMillis.length == 0) {
            throw new IllegalArgumentException("retryBackoffMillis must not be empty");
        }
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    /**
     * Validates a port argument.
     *
     * @param port candidate port
     * @return the same port when valid
     * @throws IllegalArgumentException with a readable range message when out of range
     */
    public static int requireValidPort(int port) {
        if (port < MIN_PORT || port > MAX_PORT) {
            throw new IllegalArgumentException(
                    "端口必须在 " + MIN_PORT + "–" + MAX_PORT + " 之间");
        }
        return port;
    }

    /**
     * Builds the expected live pack directory for a game directory.
     *
     * @param gameDir game directory
     * @return absolute normalized {@code gameDir/resourcepacks/lattice_live}
     */
    public static Path expectedPackDir(Path gameDir) {
        return gameDir.toAbsolutePath().normalize().resolve("resourcepacks").resolve("lattice_live");
    }

    /**
     * Validates that {@code packDir} is the expected live pack directory under {@code gameDir}.
     *
     * @throws IllegalArgumentException if either path is relative or they do not match the
     *                                  expected layout
     */
    public static void validatePackDir(Path gameDir, Path packDir) {
        if (!gameDir.isAbsolute() || !packDir.isAbsolute()) {
            throw new IllegalArgumentException("gameDir/packDir 必须是绝对路径");
        }
        Path expected = expectedPackDir(gameDir);
        if (!expected.equals(packDir.normalize())) {
            throw new IllegalArgumentException("packDir 必须位于 gameDir/resourcepacks/lattice_live");
        }
    }

    /**
     * Starts the daemon worker and begins connecting. Calling start on an already running link
     * does nothing. If a previous worker from a {@link #stop()} call is still finishing its
     * best-effort disconnect, this method waits for it to terminate before resetting state and
     * starting a new worker.
     *
     * @throws IllegalStateException if a previous worker does not terminate in time or the wait
     *                               is interrupted
     */
    public void start() {
        Thread previous;
        synchronized (lifecycleLock) {
            if (running) {
                return;
            }
            previous = worker;
        }
        if (previous != null && previous.isAlive()) {
            if (previous == Thread.currentThread()) {
                throw new IllegalStateException("不能从正在运行的连接工作线程重新启动连接");
            }
            try {
                previous.join(5_000L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("等待上一条 Blockbench 连接终止时被中断", interrupted);
            }
        }
        synchronized (lifecycleLock) {
            if (running) {
                return;
            }
            Thread alive = worker;
            if (alive != null && alive != Thread.currentThread() && alive.isAlive()) {
                throw new IllegalStateException("上一条 Blockbench 连接尚未终止");
            }
            running = true;
            lastError = null;
            active = false;
            connectionId = null;
            pluginId = null;
            lastSeq = 0;
            pollWaitMs = DEFAULT_POLL_WAIT_MS;
            setState(State.CONNECTING);
            Thread thread = new Thread(this::runLoop, "lattice-live-plugin-link-" + config.port());
            thread.setDaemon(true);
            worker = thread;
            thread.start();
        }
    }

    /**
     * Stops the link without blocking the calling thread. The worker performs a best-effort
     * {@code POST /api/v1/disconnect} before exiting.
     */
    public void stop() {
        Thread thread;
        synchronized (lifecycleLock) {
            if (!running && worker == null) {
                setState(State.DISABLED);
                return;
            }
            running = false;
            thread = worker;
            setState(State.DISABLED);
        }
        if (thread != null) {
            thread.interrupt();
        }
    }

    /**
     * Best-effort client-exit disconnect invoked from the JVM shutdown hook on its own thread.
     */
    void disconnectForShutdown() {
        String id = connectionId;
        if (id == null) {
            return;
        }
        connectionId = null;
        Thread.interrupted();
        sendDisconnectBestEffort(id, "client-exit");
    }

    /** Waits for the worker thread to finish after {@link #stop()}. */
    boolean awaitTerminated(long timeoutMillis) {
        Thread thread = worker;
        if (thread == null) {
            return true;
        }
        try {
            thread.join(Math.max(1L, timeoutMillis));
            return !thread.isAlive();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Returns the current connection state.
     *
     * @return lifecycle state
     */
    public State state() {
        return state;
    }

    /**
     * Returns whether this connection is currently the plugin's active write target.
     *
     * @return true when connected as active
     */
    public boolean active() {
        return active;
    }

    /**
     * Returns the plugin-assigned connection id while connected.
     *
     * @return connection id, or null when not connected
     */
    public @Nullable String connectionId() {
        return connectionId;
    }

    /**
     * Returns the plugin id reported by the handshake.
     *
     * @return plugin id, or null before a successful handshake
     */
    public @Nullable String pluginId() {
        return pluginId;
    }

    /**
     * Returns the last readable connection error.
     *
     * @return last error text, or null when no error is active
     */
    public @Nullable String lastError() {
        return lastError;
    }

    /**
     * Returns the configured port.
     *
     * @return plugin port
     */
    public int port() {
        return config.port();
    }

    private void runLoop() {
        boolean everConnected = false;
        boolean suppressInterrupted = false;
        String lastReportedConnectError = null;
        int backoffIndex = 0;
        try {
            while (running && !Thread.currentThread().isInterrupted()) {
                boolean connectedThisAttempt = false;
                try {
                    boolean reconnect = everConnected;
                    connect();
                    connectedThisAttempt = true;
                    everConnected = true;
                    suppressInterrupted = false;
                    lastReportedConnectError = null;
                    lastError = null;
                    backoffIndex = 0;
                    if (reconnect) {
                        chat("已重新连接 Blockbench 自动同步");
                    }
                    sendStatusBestEffort();
                    while (running && !Thread.currentThread().isInterrupted()) {
                        boolean detachPluginClosed = pollEvents();
                        if (detachPluginClosed) {
                            suppressInterrupted = true;
                        }
                        sendStatusBestEffort();
                    }
                } catch (Stopped interrupted) {
                    break;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (ConnectionExpiredException expired) {
                    if (!running) {
                        break;
                    }
                    connectionId = null;
                    lastError = "连接已失效，正在重新连接 Blockbench";
                    setState(State.RETRYING);
                } catch (HttpStatusException failure) {
                    if (!running) {
                        break;
                    }
                    String message = failure.userMessage();
                    lastError = message;
                    if (connectedThisAttempt) {
                        connectionId = null;
                        state = State.RETRYING;
                        notifyState();
                        if (!suppressInterrupted) {
                            chat("与 Blockbench 的自动同步已断开（连接中断），将自动重连");
                            suppressInterrupted = true;
                        }
                    } else {
                        connectionId = null;
                        setState(State.RETRYING);
                        if (!message.equals(lastReportedConnectError)) {
                            lastReportedConnectError = message;
                            chat(message);
                        }
                    }
                } catch (IOException failure) {
                    if (!running) {
                        break;
                    }
                    if (connectedThisAttempt) {
                        connectionId = null;
                        lastError = "与 Blockbench 的自动同步已断开（连接中断）";
                        setState(State.RETRYING);
                        if (!suppressInterrupted) {
                            chat("与 Blockbench 的自动同步已断开（连接中断），将自动重连");
                            suppressInterrupted = true;
                        }
                    } else {
                        connectionId = null;
                        String message = connectFailureMessage();
                        lastError = message;
                        setState(State.RETRYING);
                        if (!message.equals(lastReportedConnectError)) {
                            lastReportedConnectError = message;
                            chat(message);
                        }
                    }
                } catch (RuntimeException failure) {
                    if (!running) {
                        break;
                    }
                    connectionId = null;
                    String message = "与 Blockbench 的自动同步发生错误：" + safeMessage(failure);
                    lastError = message;
                    setState(State.RETRYING);
                    LOGGER.debug("Live plugin link failure", failure);
                    if (!message.equals(lastReportedConnectError)) {
                        lastReportedConnectError = message;
                        chat(message);
                    }
                }
                if (!running) {
                    break;
                }
                sleepBackoff(backoffIndex++);
            }
        } finally {
            Thread current = Thread.currentThread();
            String finalConnection = null;
            boolean ownsWorker;
            synchronized (lifecycleLock) {
                ownsWorker = worker == current;
                if (ownsWorker) {
                    finalConnection = connectionId;
                    connectionId = null;
                    active = false;
                    state = State.DISABLED;
                    worker = null;
                }
            }
            // Clear interrupt so the best-effort disconnect request can run.
            Thread.interrupted();
            if (finalConnection != null) {
                sendDisconnectBestEffort(finalConnection, "stop");
            }
            if (ownsWorker) {
                notifyState();
            }
        }
    }

    private void connect() throws IOException, InterruptedException {
        JsonObject request = new JsonObject();
        request.addProperty("protocol", PROTOCOL);
        request.addProperty("sessionId", config.sessionId());
        request.addProperty("pid", config.pid());
        request.addProperty("gameDir", config.gameDir().toString());
        request.addProperty("packDir", config.packDir().toString());
        request.addProperty("label", config.label());
        request.addProperty("latticeVersion", config.latticeVersion());
        Response response = postJson("/api/v1/connect", request.toString(), CONNECT_TIMEOUT);
        if (response.status() != 200) {
            throw HttpStatusException.from(response.status(), response.body());
        }
        JsonObject body = parseObject(response.body());
        if (body.has("ok") && !body.get("ok").getAsBoolean()) {
            throw HttpStatusException.from(200, response.body());
        }
        String nextConnectionId = requiredString(body, "connectionId", "connect response");
        String nextPluginId = optionalString(body, "pluginId", "");
        boolean nextActive = body.has("active") && body.get("active").isJsonPrimitive()
                && body.get("active").getAsBoolean();
        long nextPollWait = DEFAULT_POLL_WAIT_MS;
        if (body.has("pollTimeoutMs") && body.get("pollTimeoutMs").isJsonPrimitive()) {
            try {
                nextPollWait = body.get("pollTimeoutMs").getAsLong();
            } catch (RuntimeException ignored) {
                nextPollWait = DEFAULT_POLL_WAIT_MS;
            }
        }
        pollWaitMs = Math.max(10L, Math.min(60_000L, nextPollWait));
        connectionId = nextConnectionId;
        pluginId = nextPluginId.isBlank() ? null : nextPluginId;
        active = nextActive;
        setState(active ? State.CONNECTED_ACTIVE : State.CONNECTED_INACTIVE);
    }

    /**
     * Performs one long-poll request and handles every received event.
     *
     * @return true when a {@code detach} for plugin close was observed
     */
    private boolean pollEvents() throws IOException, InterruptedException {
        String connection = connectionId;
        if (connection == null) {
            throw new ConnectionExpiredException();
        }
        String query = "connectionId=" + urlEncode(connection)
                + "&since=" + lastSeq
                + "&wait=" + pollWaitMs;
        Response response = getJson("/api/v1/events?" + query, POLL_TIMEOUT);
        if (response.status() == 404 || response.status() == 410) {
            throw new ConnectionExpiredException();
        }
        if (response.status() != 200) {
            throw HttpStatusException.from(response.status(), response.body());
        }
        JsonObject body = parseObject(response.body());
        if (!body.has("events") || !body.get("events").isJsonArray()) {
            return false;
        }
        boolean detachPluginClosed = false;
        JsonArray events = body.getAsJsonArray("events");
        for (JsonElement element : events) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject event = element.getAsJsonObject();
            long seq = optionalLong(event, "seq", lastSeq);
            if (seq > lastSeq) {
                lastSeq = seq;
            }
            String type = optionalString(event, "type", "");
            switch (type) {
                case "detach" -> detachPluginClosed |= handleDetach(event);
                case "active" -> handleActive(event);
                case "publish" -> handlePublish(event);
                case "ping" -> {
                }
                default -> {
                }
            }
        }
        return detachPluginClosed;
    }

    private boolean handleDetach(JsonObject event) {
        String reason = optionalString(event, "reason", "");
        String message = optionalString(event, "message", "");
        boolean wasActive = active;
        active = false;
        setState(State.CONNECTED_INACTIVE);
        if (wasActive) {
            chat(message.isBlank() ? defaultDetachMessage(reason) : message);
        }
        return "plugin-closed".equals(reason);
    }

    private void handleActive(JsonObject event) {
        boolean next = event.has("active") && event.get("active").isJsonPrimitive()
                && event.get("active").getAsBoolean();
        boolean wasActive = active;
        active = next;
        State nextState = next ? State.CONNECTED_ACTIVE : State.CONNECTED_INACTIVE;
        if (nextState != state) {
            setState(nextState);
        }
        if (next && !wasActive) {
            chat("Blockbench 自动同步已连接本客户端");
        }
    }

    private void handlePublish(JsonObject event) {
        String resource = optionalString(event, "resource", "");
        String generation = optionalString(event, "generation", "");
        if (resource.isBlank()) {
            return;
        }
        try {
            mainThread.accept(() -> listener.onPublish(resource, generation));
        } catch (RuntimeException failure) {
            LOGGER.debug("Publish listener failed", failure);
        }
    }

    private void sendStatusBestEffort() throws IOException, InterruptedException {
        String connection = connectionId;
        if (connection == null || !running) {
            return;
        }
        try {
            StatusReport report = statusSupplier.get();
            if (report == null) {
                report = new StatusReport(false, false, null, 0L, null);
            }
            JsonObject request = new JsonObject();
            request.addProperty("connectionId", connection);
            request.addProperty("playerInWorld", report.playerInWorld());
            request.addProperty("mounted", report.mounted());
            if (report.lastMarkerGeneration() == null) {
                request.add("lastMarkerGeneration", JsonNull.INSTANCE);
            } else {
                request.addProperty("lastMarkerGeneration", report.lastMarkerGeneration());
            }
            request.addProperty("completedReloads", report.completedReloads());
            if (report.lastError() == null) {
                request.add("lastError", JsonNull.INSTANCE);
            } else {
                request.addProperty("lastError", report.lastError());
            }
            Response response = postJson("/api/v1/status", request.toString(), REQUEST_TIMEOUT);
            if (response.status() == 404 || response.status() == 410) {
                throw new ConnectionExpiredException();
            }
            if (response.status() == 200) {
                JsonObject body = parseObject(response.body());
                if (body.has("active") && body.get("active").isJsonPrimitive()) {
                    boolean next = body.get("active").getAsBoolean();
                    if (next != active) {
                        active = next;
                        setState(active ? State.CONNECTED_ACTIVE : State.CONNECTED_INACTIVE);
                    }
                }
            }
        } catch (ConnectionExpiredException expired) {
            throw expired;
        } catch (HttpStatusException failure) {
            // Status reporting is advisory; keep the event long-poll connection alive.
            lastError = failure.userMessage();
        } catch (IOException | RuntimeException failure) {
            // Status reporting is advisory; keep the event long-poll connection alive.
            LOGGER.debug("Live plugin status report failed", failure);
        }
    }

    private void sendDisconnectBestEffort(String connection, String reason) {
        try {
            JsonObject request = new JsonObject();
            request.addProperty("connectionId", connection);
            request.addProperty("reason", reason);
            postJson("/api/v1/disconnect", request.toString(), DISCONNECT_TIMEOUT);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ignored) {
            // Best effort: the plugin also reaps dead connections from closed long-polls and pids.
        }
    }

    private Response postJson(String path, String body, Duration timeout)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Lattice-Protocol", String.valueOf(PROTOCOL))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return sendLimited(request);
    }

    private Response getJson(String path, Duration timeout)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-Lattice-Protocol", String.valueOf(PROTOCOL))
                .GET()
                .build();
        return sendLimited(request);
    }

    private Response sendLimited(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<InputStream> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IllegalArgumentException invalidUri) {
            throw new IOException("无效的插件地址", invalidUri);
        } catch (IOException failure) {
            if (Thread.currentThread().isInterrupted()) {
                throw new Stopped();
            }
            throw failure;
        }
        try (InputStream input = response.body()) {
            String body = readLimited(input, MAX_RESPONSE_BYTES);
            return new Response(response.statusCode(), body);
        }
    }

    private record Response(int status, String body) {
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + config.port() + path);
    }

    private static String readLimited(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        for (int read; (read = input.read(buffer)) != -1; ) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("插件响应超过大小限制");
            }
            output.write(buffer, 0, read);
        }
        return output.toString(StandardCharsets.UTF_8);
    }

    private static JsonObject parseObject(String body) throws IOException {
        try {
            JsonElement element = JsonParser.parseString(body);
            if (!element.isJsonObject()) {
                throw new IOException("插件响应不是 JSON 对象");
            }
            return element.getAsJsonObject();
        } catch (IOException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new IOException("无法解析插件 JSON 响应", failure);
        }
    }

    private static String requiredString(JsonObject object, String key, String context) throws IOException {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()
                || object.get(key).getAsString().isBlank()) {
            throw new IOException(context + "缺少 " + key);
        }
        return object.get(key).getAsString();
    }

    private static String optionalString(JsonObject object, String key, String fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()) {
            return fallback;
        }
        return object.get(key).getAsString();
    }

    private static long optionalLong(JsonObject object, String key, long fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return object.get(key).getAsLong();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String defaultDetachMessage(String reason) {
        return switch (reason) {
            case "switched" -> "与 Blockbench 的自动同步已断开（已切换到另一个游戏客户端）";
            case "plugin-closed" -> "与 Blockbench 的自动同步已断开（Blockbench 已关闭）";
            default -> "与 Blockbench 的自动同步已断开";
        };
    }

    private String connectFailureMessage() {
        return "无法连接 Blockbench 插件（127.0.0.1:" + config.port()
                + "）：请确认 Blockbench 已打开、插件已加载且端口一致";
    }

    private static String safeMessage(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    private void setState(State nextState) {
        state = nextState;
        notifyState();
    }

    private void notifyState() {
        State snapshot = state;
        try {
            mainThread.accept(() -> listener.onStateChanged(snapshot));
        } catch (RuntimeException failure) {
            LOGGER.debug("State listener failed", failure);
        }
    }

    private void chat(String message) {
        try {
            mainThread.accept(() -> listener.onChatMessage(message));
        } catch (RuntimeException failure) {
            LOGGER.debug("Chat listener failed", failure);
        }
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void sleepBackoff(int attempt) {
        long delay = retryBackoffMillis[Math.min(attempt, retryBackoffMillis.length - 1)];
        if (delay <= 0 || !running) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class Stopped extends IOException {
        private Stopped() {
            super("link stopped");
        }
    }

    private static final class ConnectionExpiredException extends IOException {
        private ConnectionExpiredException() {
            super("connection expired");
        }
    }

    private static final class HttpStatusException extends IOException {
        private final int status;
        private final String reason;
        private final String message;

        private HttpStatusException(int status, String reason, String message) {
            super(message);
            this.status = status;
            this.reason = reason;
            this.message = message;
        }

        static HttpStatusException from(int status, @Nullable String body) {
            String reason = "";
            String message = "";
            if (body != null && !body.isBlank()) {
                try {
                    JsonElement element = JsonParser.parseString(body);
                    if (element.isJsonObject()) {
                        JsonObject object = element.getAsJsonObject();
                        reason = optionalString(object, "reason", "");
                        message = optionalString(object, "message", "");
                    }
                } catch (RuntimeException ignored) {
                    // Non-JSON error body still maps by status code.
                }
            }
            return new HttpStatusException(status, reason, message);
        }

        String userMessage() {
            if (status == 426) {
                return "Blockbench 插件 Lattice 协议版本不兼容，请更新插件/模组";
            }
            if (status == 403) {
                return "插件拒绝了连接（安全校验未通过）";
            }
            if (status == 400) {
                if (!message.isBlank()) {
                    return message;
                }
                if ("invalid-pack-dir".equals(reason)) {
                    return "packDir 必须位于 gameDir/resourcepacks/lattice_live";
                }
                return "插件拒绝了连接请求（invalid-request）";
            }
            if (status == 503) {
                return message.isBlank() ? "Blockbench 插件服务繁忙，稍后自动重试" : message;
            }
            if (!message.isBlank()) {
                return message;
            }
            return "Blockbench 插件返回错误（HTTP " + status + "）";
        }
    }

}
