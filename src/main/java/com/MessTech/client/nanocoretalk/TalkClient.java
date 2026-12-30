package com.MessTech.client.nanocoretalk;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.MessTech.client.nanocoretalk.TalkStore.Chat;
import com.MessTech.client.nanocoretalk.TalkStore.Turn;

/** One client-local conversation survives closing the machine. Only the UI thread changes the visible state. */
final class TalkClient {

    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "MessTech NanoCore Talk");
        thread.setDaemon(true);
        return thread;
    });

    final TalkStore store;
    TalkSettings settings = new TalkSettings();
    String effort;
    Chat chat = new Chat(UUID.randomUUID());
    String notice = "";
    int status;
    int revision;
    private TalkApi api;
    private CompletableFuture<Result> pending;

    TalkClient(TalkStore store) {
        this.store = store;
        try {
            settings = store.settings();
        } catch (IOException e) {
            notice = "configError";
        }
        api = new TalkApi(settings);
        effort = settings.defaultEffort;
    }

    void configure(TalkSettings saved) throws IOException {
        if (busy()) return;
        store.save(saved);
        // Do not send the previous conversation to a different service automatically.
        if (!settings.baseUrl.equals(saved.baseUrl) || !settings.apiKey.equals(saved.apiKey)) newChat();
        settings = saved;
        api = new TalkApi(saved);
        effort = saved.defaultEffort;
        update("saved");
    }

    void newChat() {
        if (busy()) return;
        chat = new Chat(UUID.randomUUID());
        effort = settings.defaultEffort;
        update("");
    }

    void restore(Path path) throws IOException {
        if (busy()) return;
        chat = store.load(path);
        effort = settings.defaultEffort;
        update("restored");
    }

    boolean busy() {
        return pending != null;
    }

    boolean retryable() {
        return !busy() && !chat.turns.isEmpty() && chat.last().answer == null;
    }

    boolean send(String text) {
        if (busy() || text.isEmpty()) return false;
        if (!settings.valid()) {
            update("setup");
            return false;
        }
        if (!settings.apiKey.isEmpty() && text.contains(settings.apiKey)) {
            update("secret");
            return false;
        }
        if (!retryable() || !chat.last().question.equals(text)) chat.turns.add(new Turn(text));
        // Earlier turns are immutable. Publish the new answer only after the worker finishes saving it.
        Chat snapshot = new Chat(chat.id);
        snapshot.turns.addAll(chat.turns);
        snapshot.turns.set(snapshot.turns.size() - 1, new Turn(text));
        String level = effort;
        pending = CompletableFuture.supplyAsync(() -> complete(snapshot, level), worker);
        update("waiting");
        return true;
    }

    private Result complete(Chat snapshot, String level) {
        try {
            store.save(snapshot);
            try {
                snapshot.last().answer = api.ask(snapshot, level);
            } catch (TalkApi.Failure failure) {
                return new Result(null, failure.status == 0 ? "invalidReply" : "http", failure.status);
            } catch (SocketTimeoutException timeout) {
                return new Result(null, "timeout", 0);
            } catch (IOException network) {
                return new Result(null, "network", 0);
            }
            store.save(snapshot);
            return new Result(snapshot.last().answer, "", 0);
        } catch (IOException | RuntimeException failure) {
            return new Result(snapshot.last().answer, "storage", 0);
        }
    }

    void poll() {
        if (!busy() || !pending.isDone()) return;
        Result result = pending.join();
        pending = null;
        chat.last().answer = result.answer;
        status = result.status;
        update(result.notice);
    }

    private void update(String message) {
        notice = message;
        revision++;
    }

    private static final class Result {

        final String answer;
        final String notice;
        final int status;

        Result(String answer, String notice, int status) {
            this.answer = answer;
            this.notice = notice;
            this.status = status;
        }
    }
}
