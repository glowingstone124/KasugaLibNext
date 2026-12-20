package cn.kycraft.lattice.rendering.models.mc.component;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LivePluginLinkTest {
    private static final long[] FAST_BACKOFF = {30L, 60L, 120L};

    @TempDir
    Path tempDir;

    private final List<FakePlugin> plugins = new ArrayList<>();
    private final List<LivePluginLink> links = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (LivePluginLink link : links) {
            link.stop();
            link.awaitTerminated(2_000L);
        }
        for (FakePlugin plugin : plugins) {
            plugin.close();
        }
    }

    @Test
    void handshakeSendsProtocolFieldsAndHandlesPublishDetachAndStatus() throws Exception {
        FakePlugin plugin = startPlugin();
        AtomicBoolean detached = new AtomicBoolean();
        AtomicInteger eventCalls = new AtomicInteger();
        plugin.connectResponder = (exchange, body) -> respondJson(exchange, 200,
                "{\"ok\":true,\"protocol\":1,\"pluginId\":\"bb-test\",\"connectionId\":\"conn-1\","
                        + "\"active\":true,\"pollTimeoutMs\":40}");
        plugin.eventsResponder = (exchange, body) -> {
            if (eventCalls.getAndIncrement() == 0) {
                detached.set(true);
                respondJson(exchange, 200, """
                        {"ok":true,"serverTime":1,"events":[
                          {"seq":1,"type":"ping"},
                          {"seq":2,"type":"publish","resource":"lattice_live:models/foo.bbmodel","generation":"g1"},
                          {"seq":3,"type":"detach","reason":"switched"}
                        ]}""");
            } else {
                try {
                    Thread.sleep(15);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                respondJson(exchange, 200, "{\"ok\":true,\"events\":[]}");
            }
        };
        plugin.statusResponder = (exchange, body) -> respondJson(exchange, 200,
                "{\"ok\":true,\"active\":" + !detached.get() + "}");

        List<String> chats = new CopyOnWriteArrayList<>();
        List<String> publishes = new CopyOnWriteArrayList<>();
        LivePluginLink link = newLink(plugin.port(),
                () -> new LivePluginLink.StatusReport(true, true, "gen-a", 3L, null),
                listener(chats, publishes), FAST_BACKOFF);
        link.start();

        assertTrue(await(() -> "lattice_live:models/foo.bbmodel:g1".equals(
                        publishes.isEmpty() ? null : publishes.getFirst()), 3_000),
                "publish event was not delivered");
        assertTrue(await(() -> link.state() == LivePluginLink.State.CONNECTED_INACTIVE, 3_000));
        assertTrue(await(() -> chats.contains("与 Blockbench 的自动同步已断开（已切换到另一个游戏客户端）"), 3_000));
        assertFalse(link.active());
        assertEquals("conn-1", link.connectionId());
        assertEquals("bb-test", link.pluginId());

        assertFalse(plugin.connectRequests.isEmpty());
        JsonObject connectRequest = plugin.connectRequests.getFirst();
        assertEquals(1, connectRequest.get("protocol").getAsInt());
        assertEquals("session-1", connectRequest.get("sessionId").getAsString());
        assertEquals(4242L, connectRequest.get("pid").getAsLong());
        assertEquals(config().gameDir().toString(), connectRequest.get("gameDir").getAsString());
        assertEquals(config().packDir().toString(), connectRequest.get("packDir").getAsString());
        assertEquals("Steve · world", connectRequest.get("label").getAsString());
        assertEquals("1.0.0-test", connectRequest.get("latticeVersion").getAsString());

        Map<String, String> headers = plugin.connectHeaders.getFirst();
        assertTrue(headers.getOrDefault("content-type", "").startsWith("application/json"));
        assertEquals("1", headers.get("x-lattice-protocol"));
        assertFalse(headers.containsKey("origin"));
        assertFalse(headers.containsKey("referer"));
        assertTrue(headers.getOrDefault("host", "").startsWith("127.0.0.1:" + plugin.port()));

        assertFalse(plugin.eventQueries.isEmpty());
        String firstQuery = plugin.eventQueries.getFirst();
        assertTrue(firstQuery.contains("connectionId=conn-1"), firstQuery);
        assertTrue(firstQuery.contains("since=0"), firstQuery);
        assertTrue(firstQuery.contains("wait=40"), firstQuery);

        assertFalse(plugin.statusRequests.isEmpty());
        JsonObject status = plugin.statusRequests.getFirst();
        assertEquals("conn-1", status.get("connectionId").getAsString());
        assertTrue(status.get("playerInWorld").getAsBoolean());
        assertTrue(status.get("mounted").getAsBoolean());
        assertEquals("gen-a", status.get("lastMarkerGeneration").getAsString());
        assertEquals(3L, status.get("completedReloads").getAsLong());
        assertTrue(status.get("lastError").isJsonNull());

        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
        assertTrue(await(() -> plugin.disconnectRequests.size() == 1, 1_500));
        JsonObject disconnect = plugin.disconnectRequests.getFirst();
        assertEquals("conn-1", disconnect.get("connectionId").getAsString());
        assertEquals("stop", disconnect.get("reason").getAsString());
    }

    @Test
    void protocolMismatch426ShowsReadableMessageAndRetries() throws Exception {
        FakePlugin plugin = startPlugin();
        AtomicInteger connects = new AtomicInteger();
        plugin.connectResponder = (exchange, body) -> {
            connects.incrementAndGet();
            respondJson(exchange, 426, "{\"ok\":false,\"reason\":\"protocol-mismatch\"}");
        };
        List<String> chats = new CopyOnWriteArrayList<>();
        LivePluginLink link = newLink(plugin.port(), () -> new LivePluginLink.StatusReport(false, true, null, 0L, null),
                listener(chats, new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();

        assertTrue(await(() -> chats.stream().anyMatch(message -> message.contains("协议版本不兼容")), 3_000));
        assertTrue(await(() -> connects.get() >= 2, 3_000), "link should retry after 426");
        assertEquals(LivePluginLink.State.RETRYING, link.state());
        assertNotNull(link.lastError());
        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
    }

    @Test
    void invalidPackDir400ShowsPluginReason() throws Exception {
        FakePlugin plugin = startPlugin();
        plugin.connectResponder = (exchange, body) -> respondJson(exchange, 400,
                "{\"ok\":false,\"reason\":\"invalid-pack-dir\","
                        + "\"message\":\"packDir 必须位于 gameDir/resourcepacks/lattice_live\"}");
        List<String> chats = new CopyOnWriteArrayList<>();
        LivePluginLink link = newLink(plugin.port(), () -> new LivePluginLink.StatusReport(false, true, null, 0L, null),
                listener(chats, new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();

        assertTrue(await(() -> chats.contains("packDir 必须位于 gameDir/resourcepacks/lattice_live"), 3_000));
        assertEquals(LivePluginLink.State.RETRYING, link.state());
        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
    }

    @Test
    void reconnectsAfterConnectionLossAndDisconnectsNewConnectionOnStop() throws Exception {
        FakePlugin plugin = startPlugin();
        AtomicInteger connects = new AtomicInteger();
        AtomicInteger events = new AtomicInteger();
        plugin.connectResponder = (exchange, body) -> {
            int index = connects.incrementAndGet();
            respondJson(exchange, 200,
                    "{\"ok\":true,\"protocol\":1,\"pluginId\":\"bb\",\"connectionId\":\"conn-" + index
                            + "\",\"active\":true,\"pollTimeoutMs\":30}");
        };
        plugin.eventsResponder = (exchange, body) -> {
            if (events.getAndIncrement() == 0) {
                exchange.sendResponseHeaders(200, 100);
                OutputStream out = exchange.getResponseBody();
                out.write("{\"ok\":".getBytes(StandardCharsets.UTF_8));
                out.flush();
                exchange.close();
            } else {
                try {
                    Thread.sleep(15);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                respondJson(exchange, 200, "{\"ok\":true,\"events\":[]}");
            }
        };
        plugin.statusResponder = (exchange, body) -> respondJson(exchange, 200, "{\"ok\":true,\"active\":true}");

        List<String> chats = new CopyOnWriteArrayList<>();
        LivePluginLink link = newLink(plugin.port(), () -> new LivePluginLink.StatusReport(true, true, null, 1L, null),
                listener(chats, new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();

        assertTrue(await(() -> chats.contains("与 Blockbench 的自动同步已断开（连接中断），将自动重连"), 3_000));
        assertTrue(await(() -> connects.get() >= 2, 3_000));
        assertTrue(await(() -> chats.contains("已重新连接 Blockbench 自动同步"), 3_000));
        assertTrue(await(() -> link.state() == LivePluginLink.State.CONNECTED_ACTIVE, 3_000));
        assertEquals("conn-2", link.connectionId());

        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
        assertTrue(await(() -> plugin.disconnectRequests.size() == 1, 1_500));
        assertEquals("conn-2", plugin.disconnectRequests.getFirst().get("connectionId").getAsString());
    }

    @Test
    void unreachablePluginReportsConnectFailureOnceAndKeepsRetrying() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        List<String> chats = new CopyOnWriteArrayList<>();
        LivePluginLink link = newLink(port, () -> new LivePluginLink.StatusReport(false, false, null, 0L, null),
                listener(chats, new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();

        String expected = "无法连接 Blockbench 插件（127.0.0.1:" + port
                + "）：请确认 Blockbench 已打开、插件已加载且端口一致";
        assertTrue(await(() -> chats.contains(expected), 3_000));
        sleep(200);
        assertEquals(1, chats.stream().filter(expected::equals).count(),
                "connect failure message should be deduplicated across retries");
        assertEquals(LivePluginLink.State.RETRYING, link.state());
        assertNotNull(link.lastError());
        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
        assertEquals(LivePluginLink.State.DISABLED, link.state());
    }

    @Test
    void validatesPortAndPackDirConfiguration() {
        assertEquals(48721, LivePluginLink.DEFAULT_PORT);
        assertEquals(LiveModelSync.DEFAULT_PORT, LivePluginLink.DEFAULT_PORT);
        assertEquals(1024, LivePluginLink.requireValidPort(1024));
        assertEquals(65535, LivePluginLink.requireValidPort(65535));
        assertThrows(IllegalArgumentException.class, () -> LivePluginLink.requireValidPort(1023));
        assertThrows(IllegalArgumentException.class, () -> LivePluginLink.requireValidPort(65536));

        Path gameDir = tempDir.toAbsolutePath().normalize();
        Path packDir = gameDir.resolve("resourcepacks").resolve("lattice_live");
        LivePluginLink.Config valid = new LivePluginLink.Config(
                48721, gameDir, packDir, 7L, "session", "label", "v1");
        assertEquals(gameDir, valid.gameDir());
        assertEquals(packDir, valid.packDir());

        assertThrows(IllegalArgumentException.class, () -> new LivePluginLink.Config(
                48721, gameDir, gameDir.resolve("resourcepacks").resolve("other"), 7L, "s", "", "v"));
        assertThrows(IllegalArgumentException.class, () -> new LivePluginLink.Config(
                48721, Path.of("relative"), Path.of("relative/resourcepacks/lattice_live"),
                7L, "s", "", "v"));
        assertThrows(IllegalArgumentException.class, () -> new LivePluginLink.Config(
                1023, gameDir, packDir, 7L, "s", "", "v"));
        assertEquals("unknown", new LivePluginLink.Config(
                48721, gameDir, packDir, 7L, "s", null, null).latticeVersion());
    }

    @Test
    void rapidStopStartWaitsForOldWorkerAndDoesNotClearNewConnection() throws Exception {
        FakePlugin plugin = startPlugin();
        AtomicInteger connects = new AtomicInteger();
        plugin.connectResponder = (exchange, body) -> {
            int index = connects.incrementAndGet();
            respondJson(exchange, 200,
                    "{\"ok\":true,\"protocol\":1,\"pluginId\":\"bb\",\"connectionId\":\"conn-" + index
                            + "\",\"active\":true,\"pollTimeoutMs\":30}");
        };
        plugin.eventsResponder = (exchange, body) -> {
            try {
                Thread.sleep(20);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            try {
                respondJson(exchange, 200, "{\"ok\":true,\"events\":[]}");
            } catch (IOException ignored) {
                exchange.close();
            }
        };
        plugin.statusResponder = (exchange, body) -> respondJson(exchange, 200, "{\"ok\":true,\"active\":true}");

        LivePluginLink link = newLink(plugin.port(), () -> new LivePluginLink.StatusReport(true, true, null, 0L, null),
                listener(new CopyOnWriteArrayList<>(), new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();
        assertTrue(await(() -> "conn-1".equals(link.connectionId())
                && link.state() == LivePluginLink.State.CONNECTED_ACTIVE, 3_000));

        link.stop();
        link.start();
        assertTrue(await(() -> "conn-2".equals(link.connectionId())
                && link.state() == LivePluginLink.State.CONNECTED_ACTIVE, 3_000));

        sleep(150);
        assertEquals("conn-2", link.connectionId(), "old worker must not clear the new connection id");
        assertEquals(LivePluginLink.State.CONNECTED_ACTIVE, link.state());
        assertTrue(link.active());
        assertTrue(await(() -> plugin.disconnectRequests.size() == 1, 1_500));
        assertEquals("conn-1", plugin.disconnectRequests.getFirst().get("connectionId").getAsString());
        assertFalse(plugin.disconnectRequests.stream()
                .anyMatch(request -> "conn-2".equals(request.get("connectionId").getAsString())),
                "old worker must not disconnect the new connection");

        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
        assertTrue(await(() -> plugin.disconnectRequests.size() == 2, 1_500));
        assertEquals(1, plugin.disconnectRequests.stream()
                .filter(request -> "conn-2".equals(request.get("connectionId").getAsString()))
                .count());
    }

    @Test
    void stopBeforeConnectDoesNotSendDisconnect() throws Exception {
        FakePlugin plugin = startPlugin();
        plugin.connectResponder = (exchange, body) -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            try {
                respondJson(exchange, 426, "{\"ok\":false,\"reason\":\"protocol-mismatch\"}");
            } catch (IOException ignored) {
                exchange.close();
            }
        };
        LivePluginLink link = newLink(plugin.port(), () -> new LivePluginLink.StatusReport(false, true, null, 0L, null),
                listener(new CopyOnWriteArrayList<>(), new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();
        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
        sleep(80);
        assertTrue(plugin.disconnectRequests.isEmpty());
        assertNull(link.connectionId());
    }

    @Test
    void callbacksAreQueuedUntilMainThreadDispatcherDrains() throws Exception {
        FakePlugin plugin = startPlugin();
        plugin.connectResponder = (exchange, body) -> respondJson(exchange, 426,
                "{\"ok\":false,\"reason\":\"protocol-mismatch\"}");
        java.util.concurrent.ConcurrentLinkedQueue<Runnable> mainQueue = new java.util.concurrent.ConcurrentLinkedQueue<>();
        List<String> chats = new CopyOnWriteArrayList<>();
        Path gameDir = tempDir.toAbsolutePath().normalize();
        LivePluginLink.Config config = new LivePluginLink.Config(
                plugin.port(), gameDir, LivePluginLink.expectedPackDir(gameDir),
                4242L, "session-1", "Steve", "1.0.0-test");
        LivePluginLink link = new LivePluginLink(
                config,
                () -> new LivePluginLink.StatusReport(false, true, null, 0L, null),
                mainQueue::add,
                listener(chats, new CopyOnWriteArrayList<>()),
                FAST_BACKOFF);
        links.add(link);
        link.start();

        assertTrue(await(() -> !mainQueue.isEmpty(), 3_000));
        assertTrue(chats.isEmpty(), "chat callbacks must wait for the main-thread queue");
        long deadline = System.nanoTime() + 3_000_000_000L;
        while (System.nanoTime() < deadline
                && chats.stream().noneMatch(message -> message.contains("协议版本不兼容"))) {
            Runnable runnable = mainQueue.poll();
            if (runnable != null) {
                runnable.run();
            } else {
                Thread.sleep(10);
            }
        }
        assertTrue(chats.stream().anyMatch(message -> message.contains("协议版本不兼容")));
        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
    }

    @Test
    void connectTimeoutReportsReadableFailure() throws Exception {
        FakePlugin plugin = startPlugin();
        plugin.connectResponder = (exchange, body) -> {
            try {
                Thread.sleep(3_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                respondJson(exchange, 200, "{}");
            } catch (IOException ignored) {
                exchange.close();
            }
        };
        List<String> chats = new CopyOnWriteArrayList<>();
        LivePluginLink link = newLink(plugin.port(),
                () -> new LivePluginLink.StatusReport(false, true, null, 0L, null),
                listener(chats, new CopyOnWriteArrayList<>()), FAST_BACKOFF);
        link.start();

        String expected = "无法连接 Blockbench 插件（127.0.0.1:" + plugin.port()
                + "）：请确认 Blockbench 已打开、插件已加载且端口一致";
        assertTrue(await(() -> chats.contains(expected), 5_000), "connect timeout should produce the readable failure");
        assertEquals(LivePluginLink.State.RETRYING, link.state());
        link.stop();
        assertTrue(link.awaitTerminated(2_000L));
    }

    private LivePluginLink.Config config() {
        Path gameDir = tempDir.toAbsolutePath().normalize();
        Path packDir = LivePluginLink.expectedPackDir(gameDir);
        return new LivePluginLink.Config(
                48721, gameDir, packDir, 4242L, "session-1", "Steve · world", "1.0.0-test");
    }

    private LivePluginLink newLink(
            int port,
            java.util.function.Supplier<LivePluginLink.StatusReport> status,
            LivePluginLink.Listener listener,
            long[] backoff
    ) {
        Path gameDir = tempDir.toAbsolutePath().normalize();
        Path packDir = LivePluginLink.expectedPackDir(gameDir);
        LivePluginLink.Config config = new LivePluginLink.Config(
                port, gameDir, packDir, 4242L, "session-1", "Steve · world", "1.0.0-test");
        LivePluginLink link = new LivePluginLink(config, status, Runnable::run, listener, backoff);
        links.add(link);
        return link;
    }

    private static LivePluginLink.Listener listener(List<String> chats, List<String> publishes) {
        return new LivePluginLink.Listener() {
            @Override
            public void onChatMessage(String message) {
                chats.add(message);
            }

            @Override
            public void onPublish(String resource, String generation) {
                publishes.add(resource + ":" + generation);
            }
        };
    }

    private FakePlugin startPlugin() throws IOException {
        FakePlugin plugin = new FakePlugin();
        plugins.add(plugin);
        return plugin;
    }

    private static boolean await(BooleanSupplier condition, long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(10);
        }
        return condition.getAsBoolean();
    }

    private static void sleep(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }

    private static void respondJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private interface Responder {
        void respond(HttpExchange exchange, String body) throws IOException;
    }

    private static final class FakePlugin implements AutoCloseable {
        private final HttpServer server;
        private final ExecutorService executor;
        final List<JsonObject> connectRequests = new CopyOnWriteArrayList<>();
        final List<Map<String, String>> connectHeaders = new CopyOnWriteArrayList<>();
        final List<String> eventQueries = new CopyOnWriteArrayList<>();
        final List<JsonObject> statusRequests = new CopyOnWriteArrayList<>();
        final List<JsonObject> disconnectRequests = new CopyOnWriteArrayList<>();
        volatile Responder connectResponder = (exchange, body) -> respondJson(exchange, 500, "{}");
        volatile Responder eventsResponder = (exchange, body) -> respondJson(exchange, 500, "{}");
        volatile Responder statusResponder = (exchange, body) -> respondJson(exchange, 200,
                "{\"ok\":true,\"active\":true}");
        volatile Responder disconnectResponder = (exchange, body) -> respondJson(exchange, 200,
                "{\"ok\":true}");

        private FakePlugin() throws IOException {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            executor = Executors.newCachedThreadPool(runnable -> {
                Thread thread = new Thread(runnable, "fake-plugin-http");
                thread.setDaemon(true);
                return thread;
            });
            server.setExecutor(executor);
            server.createContext("/api/v1/connect", exchange -> handle(exchange, Kind.CONNECT));
            server.createContext("/api/v1/events", exchange -> handle(exchange, Kind.EVENTS));
            server.createContext("/api/v1/status", exchange -> handle(exchange, Kind.STATUS));
            server.createContext("/api/v1/disconnect", exchange -> handle(exchange, Kind.DISCONNECT));
            server.start();
        }

        int port() {
            return server.getAddress().getPort();
        }

        private void handle(HttpExchange exchange, Kind kind) throws IOException {
            try {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> headers = new HashMap<>();
                exchange.getRequestHeaders().forEach((key, values) -> headers.put(
                        key.toLowerCase(Locale.ROOT), values.isEmpty() ? "" : values.getFirst()));
                switch (kind) {
                    case CONNECT -> {
                        connectHeaders.add(Collections.unmodifiableMap(headers));
                        connectRequests.add(JsonParser.parseString(body).getAsJsonObject());
                        connectResponder.respond(exchange, body);
                    }
                    case EVENTS -> {
                        String query = exchange.getRequestURI().getQuery();
                        eventQueries.add(query == null ? "" : query);
                        eventsResponder.respond(exchange, body);
                    }
                    case STATUS -> {
                        statusRequests.add(JsonParser.parseString(body).getAsJsonObject());
                        statusResponder.respond(exchange, body);
                    }
                    case DISCONNECT -> {
                        disconnectRequests.add(JsonParser.parseString(body).getAsJsonObject());
                        disconnectResponder.respond(exchange, body);
                    }
                }
            } catch (RuntimeException | IOException failure) {
                try {
                    respondJson(exchange, 500, "{\"ok\":false,\"reason\":\"test-error\"}");
                } catch (IOException ignored) {
                    exchange.close();
                }
            }
        }

        @Override
        public void close() {
            server.stop(0);
            executor.shutdownNow();
        }

        private enum Kind {
            CONNECT,
            EVENTS,
            STATUS,
            DISCONNECT
        }
    }
}
