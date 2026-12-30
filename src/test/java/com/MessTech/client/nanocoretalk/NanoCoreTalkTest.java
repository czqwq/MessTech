package com.MessTech.client.nanocoretalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.MessTech.client.nanocoretalk.TalkStore.Chat;
import com.MessTech.client.nanocoretalk.TalkStore.Turn;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

public class NanoCoreTalkTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private static final String KEY = "test-local-only";
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> request = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private final TalkSettings settings = new TalkSettings();
    private TalkStore store;
    private HttpServer server;

    @Before
    public void start() throws Exception {
        store = new TalkStore(
            temp.getRoot()
                .toPath());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                calls.incrementAndGet();
                String route = exchange.getRequestURI()
                    .getPath();
                path.set(route);
                authorization.set(
                    exchange.getRequestHeaders()
                        .getFirst("Authorization"));
                try (InputStream in = exchange.getRequestBody()) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    int b;
                    while ((b = in.read()) != -1) bytes.write(b);
                    request.set(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                }
                if (route.startsWith("/redirect")) {
                    exchange.getResponseHeaders()
                        .add("Location", "/should-not-follow");
                    exchange.sendResponseHeaders(307, -1);
                    return;
                }
                String reply = route.endsWith("/responses")
                    ? "{\"output\":[{\"type\":\"reasoning\"},{\"type\":\"message\",\"content\":["
                        + "{\"type\":\"output_text\",\"text\":\"你好\"},{\"type\":\"output_text\",\"text\":\"世界\"}]}]}"
                    : "{\"choices\":[{\"message\":{\"content\":\"reply " + KEY + "\"}}]}";
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody()
                    .write(bytes);
            } finally {
                exchange.close();
            }
        });
        server.start();
        settings.baseUrl = "http://127.0.0.1:" + server.getAddress()
            .getPort();
        settings.apiKey = KEY;
        settings.model = "unit-test";
    }

    @After
    public void stop() {
        server.stop(0);
    }

    @Test
    public void sessionsAreIsolatedAndCredentialsStayOutOfHistoryAndBody() throws Exception {
        settings.defaultEffort = "high";
        settings.toggle("minimal");
        store.save(settings);
        TalkClient client = new TalkClient(store);
        assertEquals("high", client.effort);
        assertFalse(client.settings.levels.contains("minimal"));
        assertFalse(client.send("oops " + KEY));
        assertTrue(
            store.history()
                .isEmpty());
        send(client, "第一问");
        UUID first = client.chat.id;
        Path file = store.history()
            .get(0);
        assertEquals(
            temp.getRoot()
                .toPath()
                .resolve("chat")
                .resolve(first.toString())
                .resolve("messages.json"),
            file);
        assertFalse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains(KEY));
        assertEquals("Bearer " + KEY, authorization.get());
        assertEquals("/v1/chat/completions", path.get());
        assertFalse(
            request.get()
                .contains(KEY));
        assertEquals(
            "high",
            body().get("reasoning_effort")
                .getAsString());
        assertEquals(
            first.toString(),
            body().get("prompt_cache_key")
                .getAsString());
        assertEquals("reply ***", client.chat.last().answer);
        client.newChat();
        send(client, "第二问");
        assertNotEquals(first, client.chat.id);
        assertEquals(
            1,
            body().getAsJsonArray("messages")
                .size());
        assertEquals(
            2,
            store.history()
                .size());
        client.restore(file);
        send(client, "继续");
        assertEquals(
            3,
            body().getAsJsonArray("messages")
                .size());
        assertTrue(
            request.get()
                .contains("第一问"));
        assertFalse(
            request.get()
                .contains("第二问"));
        assertEquals(2, store.load(file).turns.size());
    }

    @Test
    public void responsesEffortAndCacheRespectSettings() throws Exception {
        settings.baseUrl += "/gateway/v1/responses/";
        settings.responses = true;
        TalkApi api = new TalkApi(settings);
        Chat chat = new Chat(UUID.randomUUID());
        chat.turns.add(new Turn("Hello"));
        assertEquals("你好\n世界", api.ask(chat, "ultra"));
        assertEquals("/gateway/v1/responses", path.get());
        assertEquals(
            "ultra",
            body().getAsJsonObject("reasoning")
                .get("effort")
                .getAsString());
        assertTrue(body().has("input"));
        assertFalse(body().has("messages"));
        assertFalse(
            body().get("store")
                .getAsBoolean());
        api.ask(chat, "ultra");
        assertEquals(1, calls.get());
        api.ask(chat, TalkSettings.AUTO);
        assertEquals(2, calls.get());
        assertFalse(body().has("reasoning"));
        settings.cache = false;
        settings.apiKey = "";
        api = new TalkApi(settings);
        api.ask(chat, "none");
        api.ask(chat, "none");
        assertEquals(4, calls.get());
        assertFalse(body().has("prompt_cache_key"));
        assertEquals(
            "none",
            body().getAsJsonObject("reasoning")
                .get("effort")
                .getAsString());
        assertEquals(null, authorization.get());
    }

    @Test
    public void redirectsNeverReceiveTheKeyAndRetryDoesNotDuplicateTurns() throws Exception {
        settings.baseUrl += "/redirect";
        store.save(settings);
        TalkClient client = new TalkClient(store);
        send(client, "test");
        assertEquals(307, client.status);
        assertEquals(1, calls.get());
        assertTrue(client.retryable());
        send(client, "test");
        assertEquals(1, client.chat.turns.size());
        assertEquals(2, calls.get());
    }

    @Test
    public void validatesEndpointsAndDefaultEffort() {
        settings.defaultEffort = "low";
        settings.toggle("low");
        assertEquals(TalkSettings.AUTO, settings.defaultEffort);
        assertEquals("medium", settings.next("minimal"));
        settings.baseUrl = "http://example.org";
        assertFalse(settings.valid());
        settings.baseUrl = "https://someone@example.org/v1";
        assertFalse(settings.valid());
        settings.baseUrl = "https://example.org/v1?token=123";
        assertFalse(settings.valid());
        settings.baseUrl = "https://example.org/v1/";
        assertEquals(
            "https://example.org/v1/chat/completions",
            settings.endpoint()
                .toString());
    }

    @Test(expected = TalkApi.Failure.class)
    public void malformedRepliesDoNotBecomeAssistantMessages() throws Exception {
        TalkApi.parse("{\"error\":{\"message\":\"secret\"}}", true);
    }

    private JsonObject body() {
        return new JsonParser().parse(request.get())
            .getAsJsonObject();
    }

    private static void send(TalkClient client, String question) throws Exception {
        assertTrue(client.send(question));
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (client.busy() && System.nanoTime() < deadline) {
            Thread.sleep(5);
            client.poll();
        }
        assertFalse(client.busy());
    }
}
