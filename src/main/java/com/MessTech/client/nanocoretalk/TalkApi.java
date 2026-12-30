package com.MessTech.client.nanocoretalk;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.MessTech.client.nanocoretalk.TalkStore.Chat;
import com.MessTech.client.nanocoretalk.TalkStore.Turn;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Used by one worker, scoped to one saved configuration. No Minecraft player or world data. */
final class TalkApi {

    static final class Failure extends IOException {

        final int status;

        Failure(int status) {
            this.status = status;
        }
    }

    static final class Reply {

        final String text;
        final long created = System.nanoTime();

        Reply(String text) {
            this.text = text;
        }
    }

    private static final int MAX_RESPONSE = 4 * 1024 * 1024;
    private static final int CONTEXT_CHARS = 48000;
    private final TalkSettings settings;
    private final Map<String, Reply> cache = new LinkedHashMap<String, Reply>(32, 0.75f, true) {

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Reply> eldest) {
            return size() > 32;
        }
    };

    TalkApi(TalkSettings settings) {
        this.settings = settings;
    }

    String ask(Chat chat, String effort) throws IOException {
        JsonObject body = request(chat, effort);
        String key = body.toString();
        if (settings.cache) {
            Reply hit = cache.get(key);
            if (hit != null && System.nanoTime() - hit.created < TimeUnit.MINUTES.toNanos(10)) return hit.text;
            body.addProperty("prompt_cache_key", chat.id.toString());
        }
        String answer = parse(post(body), settings.responses);
        if (!settings.apiKey.isEmpty()) answer = answer.replace(settings.apiKey, "***");
        if (settings.cache) cache.put(key, new Reply(answer));
        return answer;
    }

    JsonObject request(Chat chat, String effort) {
        JsonObject body = new JsonObject();
        body.addProperty("model", settings.model);
        body.addProperty("store", false);
        JsonArray messages = new JsonArray();
        int start = chat.turns.size() - 1;
        int length = chat.last().question.length();
        while (start > 0) {
            Turn previous = chat.turns.get(start - 1);
            if (previous.answer != null) length += previous.question.length() + previous.answer.length();
            if (length > CONTEXT_CHARS) break;
            start--;
        }
        for (int i = start; i < chat.turns.size(); i++) {
            Turn turn = chat.turns.get(i);
            if (turn.answer == null && i != chat.turns.size() - 1) continue;
            messages.add(message("user", turn.question));
            if (turn.answer != null) messages.add(message("assistant", turn.answer));
        }
        body.add(settings.responses ? "input" : "messages", messages);
        if (settings.levels.contains(effort)) {
            if (settings.responses) {
                JsonObject reasoning = new JsonObject();
                reasoning.addProperty("effort", effort);
                body.add("reasoning", reasoning);
            } else {
                body.addProperty("reasoning_effort", effort);
            }
        }
        return body;
    }

    private static JsonObject message(String role, String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", text);
        return message;
    }

    private String post(JsonObject body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) settings.endpoint()
            .toURL()
            .openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(180000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            if (!settings.apiKey.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + settings.apiKey);
            byte[] data = body.toString()
                .getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(data);
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new Failure(status);
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int count;
                while ((count = in.read(chunk)) != -1) {
                    if (bytes.size() + count > MAX_RESPONSE) throw new Failure(0);
                    bytes.write(chunk, 0, count);
                }
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    static String parse(String json, boolean responses) throws Failure {
        StringBuilder answer = new StringBuilder();
        try {
            JsonObject root = new JsonParser().parse(json)
                .getAsJsonObject();
            if (responses) {
                if (root.has("output_text") && root.get("output_text")
                    .isJsonPrimitive()) {
                    answer.append(
                        root.get("output_text")
                            .getAsString());
                } else {
                    for (JsonElement item : root.getAsJsonArray("output")) {
                        JsonObject output = item.getAsJsonObject();
                        if ("message".equals(
                            output.get("type")
                                .getAsString())) {
                            appendText(answer, output.get("content"), "output_text");
                        }
                    }
                }
            } else {
                JsonObject message = root.getAsJsonArray("choices")
                    .get(0)
                    .getAsJsonObject()
                    .getAsJsonObject("message");
                appendText(answer, message.get("content"), "text");
            }
        } catch (RuntimeException malformed) {
            throw new Failure(0);
        }
        String result = answer.toString()
            .trim();
        if (result.isEmpty()) throw new Failure(0);
        return result;
    }

    private static void appendText(StringBuilder result, JsonElement content, String type) {
        if (content.isJsonPrimitive()) {
            result.append(content.getAsString());
            return;
        }
        for (JsonElement part : content.getAsJsonArray()) {
            JsonObject block = part.getAsJsonObject();
            if (!type.equals(
                block.get("type")
                    .getAsString()))
                continue;
            if (result.length() != 0) result.append('\n');
            result.append(
                block.get("text")
                    .getAsString());
        }
    }
}
