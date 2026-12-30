package com.MessTech.client.nanocoretalk;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.google.gson.Gson;

final class TalkStore {

    static final class Turn {

        final String question;
        String answer;

        Turn(String question) {
            this.question = question;
        }
    }

    static final class Chat {

        final UUID id;
        final List<Turn> turns = new ArrayList<>();

        Chat(UUID id) {
            this.id = id;
        }

        Turn last() {
            return turns.get(turns.size() - 1);
        }
    }

    private static final Gson JSON = new Gson();
    private final Path config;
    private final Path chats;

    static TalkStore local() {
        String home = System.getenv("USERPROFILE");
        if (home == null || home.isEmpty()) home = System.getProperty("user.home");
        return new TalkStore(Paths.get(home, ".messtech"));
    }

    TalkStore(Path root) {
        config = root.resolve("nanocore-talk.json");
        chats = root.resolve("chat");
    }

    TalkSettings settings() throws IOException {
        if (Files.notExists(config)) return new TalkSettings();
        TalkSettings settings = read(config, TalkSettings.class);
        if (!settings.valid()) throw new IOException();
        return settings;
    }

    void save(TalkSettings settings) throws IOException {
        if (!settings.valid()) throw new IOException();
        write(config, settings);
    }

    void save(Chat chat) throws IOException {
        write(messages(chat.id), chat);
    }

    private Path messages(UUID id) {
        return chats.resolve(id.toString())
            .resolve("messages.json");
    }

    List<Path> history() throws IOException {
        if (Files.notExists(chats)) return new ArrayList<>();
        try (Stream<Path> paths = Files.list(chats)) {
            return paths.filter(
                path -> path.getFileName()
                    .toString()
                    .matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"))
                .map(path -> path.resolve("messages.json"))
                .filter(Files::isRegularFile)
                .sorted(
                    Comparator.comparingLong(
                        (Path path) -> path.toFile()
                            .lastModified())
                        .reversed())
                .collect(Collectors.toList());
        }
    }

    Chat load(Path path) throws IOException {
        Chat chat = read(path, Chat.class);
        if (chat.id == null || !path.equals(messages(chat.id)) || chat.turns == null || chat.turns.isEmpty()) {
            throw new IOException();
        }
        for (Turn turn : chat.turns) {
            if (turn == null || turn.question == null) throw new IOException();
        }
        return chat;
    }

    private static <T> T read(Path path, Class<T> type) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            T value = JSON.fromJson(reader, type);
            if (value == null) throw new IOException();
            return value;
        } catch (RuntimeException malformed) {
            // Parser exceptions can contain credentials or private text.
            throw new IOException();
        }
    }

    private static void write(Path target, Object value) throws IOException {
        Path directory = Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(directory, "nanocore-", ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                JSON.toJson(value, out);
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
