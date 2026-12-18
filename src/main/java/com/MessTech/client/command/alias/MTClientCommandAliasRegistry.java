package com.MessTech.client.command.alias;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.client.ClientCommandHandler;

import com.MessTech.init.MessTech;

/**
 * Client-only command aliases.
 * <p>
 * A matching root is intercepted by Forge's client command handler. The alias is expanded locally and then sent
 * through the normal client command handler; if the resolved name is not another client command, only the final
 * command is sent to the server. The server never receives the alias root or this mapping file.
 */
public final class MTClientCommandAliasRegistry {

    private static final File CONFIG_FILE = new File("config/commandaliases-client.txt");
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();
    private static final int MAX_EXPANSION_DEPTH = 16;
    private static final ThreadLocal<Integer> EXPANSION_DEPTH = new ThreadLocal<Integer>() {

        @Override
        protected Integer initialValue() {
            return 0;
        }
    };

    private MTClientCommandAliasRegistry() {}

    /** Loads the local file and installs the local add command plus every alias root. */
    public static void init() {
        readAliases();
        final ClientCommandHandler handler = ClientCommandHandler.instance;
        if (hasRootConflict("addAliasClient")) {
            MessTech.MT_LOG.warn("Skipping /addAliasClient because another client command already uses that name");
        } else {
            registerCommand(handler, new MTCommandAddAliasClient());
        }

        for (String root : aliasRoots()) {
            if (hasRootConflict(root)) {
                MessTech.MT_LOG
                    .warn("Skipping client alias root /{} because another client command already uses it", root);
                continue;
            }
            registerCommand(handler, new MTCommandClientAliasRoot(root));
        }
    }

    /** Adds or replaces one mapping and makes a new client-side root available immediately. */
    public static AddResult addAlias(String alias, String command) {
        final String normalizedAlias = normalizeAlias(alias);
        final String normalizedCommand = command == null ? "" : command.trim();
        if (normalizedAlias.isEmpty() || normalizedCommand.isEmpty()) return AddResult.INVALID;

        final String root = firstToken(normalizedAlias);
        if (hasRootConflict(root)) return AddResult.CONFLICT;

        ALIASES.put(normalizedAlias, normalizedCommand);
        writeAliases();
        if (!ClientCommandHandler.instance.getCommands()
            .containsKey(root)) {
            registerCommand(ClientCommandHandler.instance, new MTCommandClientAliasRoot(root));
        }
        return AddResult.ADDED;
    }

    /** Expands an intercepted alias and offers the result to the normal client command dispatcher. */
    public static void execute(ICommandSender sender, String root, String[] args) {
        final String input = join(root, args).trim();
        final String alias = findAlias(input);
        if (alias == null) throw new WrongUsageException("command.clientalias.usage", root);

        final String remaining = input.substring(alias.length())
            .trim();
        final String command = normalizeCommand(expandCommand(ALIASES.get(alias), tokenize(remaining)));
        dispatch(sender, command);
    }

    /** Suggests the next word of a configured local alias. */
    public static List<String> tabCompletion(String root, String[] args) {
        if (args.length == 0) return null;

        final String typed = args[args.length - 1];
        final Set<String> suggestions = new LinkedHashSet<>();
        for (String alias : ALIASES.keySet()) {
            final String[] words = tokenize(alias);
            if (words.length <= args.length || !matchesPath(words, root, args)) continue;
            final String suggestion = words[args.length];
            if (suggestion.regionMatches(true, 0, typed, 0, typed.length())) suggestions.add(suggestion);
        }
        return suggestions.isEmpty() ? null : new ArrayList<>(suggestions);
    }

    private static void dispatch(ICommandSender sender, String command) {
        final int depth = EXPANSION_DEPTH.get();
        if (depth >= MAX_EXPANSION_DEPTH) {
            sender.addChatMessage(new ChatComponentTranslation("command.addaliasclient.recursive"));
            return;
        }

        EXPANSION_DEPTH.set(depth + 1);
        try {
            final int result = ClientCommandHandler.instance.executeCommand(sender, command);
            if (result != 0) return;

            final Minecraft minecraft = Minecraft.getMinecraft();
            if (minecraft.thePlayer == null) {
                sender.addChatMessage(new ChatComponentTranslation("command.addaliasclient.no_player"));
                return;
            }
            minecraft.thePlayer.sendChatMessage(command);
        } finally {
            if (depth == 0) EXPANSION_DEPTH.remove();
            else EXPANSION_DEPTH.set(depth);
        }
    }

    private static boolean matchesPath(String[] words, String root, String[] args) {
        if (words.length == 0 || !words[0].equals(root)) return false;
        for (int i = 0; i < args.length - 1; i++) {
            if (i + 1 >= words.length || !words[i + 1].equals(args[i])) return false;
        }
        final String last = args[args.length - 1];
        return words[args.length].regionMatches(true, 0, last, 0, last.length());
    }

    private static String findAlias(String input) {
        String best = null;
        for (String alias : ALIASES.keySet()) {
            if (input.equals(alias) || input.startsWith(alias + " ")) {
                if (best == null || alias.length() > best.length()) best = alias;
            }
        }
        return best;
    }

    private static String expandCommand(String template, String[] remaining) {
        String expanded = template == null ? "" : template;
        int argumentIndex = 0;
        while (argumentIndex < remaining.length) {
            final int start = expanded.indexOf('%');
            if (start < 0) break;
            final int end = expanded.indexOf('%', start + 1);
            if (end < 0) break;
            expanded = expanded.substring(0, start) + remaining[argumentIndex++] + expanded.substring(end + 1);
        }

        final StringBuilder builder = new StringBuilder(expanded);
        for (int i = argumentIndex; i < remaining.length; i++) builder.append(' ')
            .append(remaining[i]);
        return builder.toString();
    }

    private static String normalizeCommand(String command) {
        final String trimmed = command.trim();
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    private static Set<String> aliasRoots() {
        final Set<String> roots = new LinkedHashSet<>();
        for (String alias : ALIASES.keySet()) roots.add(firstToken(alias));
        return roots;
    }

    private static void registerCommand(ClientCommandHandler handler, ICommand command) {
        if (!handler.getCommands()
            .containsKey(command.getCommandName())) {
            handler.registerCommand(command);
        }
    }

    private static boolean hasRootConflict(String root) {
        final ICommand existing = ClientCommandHandler.instance.getCommands()
            .get(root);
        return existing != null && !(existing instanceof MTCommandClientAliasRoot);
    }

    private static void readAliases() {
        ALIASES.clear();
        if (!CONFIG_FILE.isFile()) return;

        try {
            for (String line : Files.readAllLines(CONFIG_FILE.toPath(), StandardCharsets.UTF_8)) {
                final int separator = line.indexOf('|');
                if (separator <= 0) continue;
                final String alias = normalizeAlias(line.substring(0, separator));
                final String command = line.substring(separator + 1)
                    .trim();
                if (!alias.isEmpty() && !command.isEmpty()) ALIASES.put(alias, command);
            }
        } catch (IOException e) {
            MessTech.MT_LOG.error("Failed to read client command aliases from " + CONFIG_FILE, e);
        }
    }

    private static void writeAliases() {
        try {
            final Path path = CONFIG_FILE.toPath();
            final Path parent = path.getParent();
            if (parent != null) Files.createDirectories(parent);

            final StringBuilder contents = new StringBuilder();
            for (Map.Entry<String, String> entry : ALIASES.entrySet()) {
                contents.append(entry.getKey())
                    .append(" | ")
                    .append(entry.getValue())
                    .append(System.lineSeparator());
            }
            Files.write(
                path,
                contents.toString()
                    .getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            MessTech.MT_LOG.error("Failed to write client command aliases to " + CONFIG_FILE, e);
        }
    }

    private static String normalizeAlias(String alias) {
        return alias == null ? ""
            : alias.trim()
                .replaceAll("\\s+", " ");
    }

    private static String firstToken(String value) {
        final String[] words = tokenize(value);
        return words.length == 0 ? "" : words[0];
    }

    private static String[] tokenize(String value) {
        final String trimmed = value == null ? "" : value.trim();
        return trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
    }

    private static String join(String root, String[] args) {
        final StringBuilder builder = new StringBuilder(root);
        for (String argument : args) builder.append(' ')
            .append(argument);
        return builder.toString();
    }

    public enum AddResult {
        ADDED,
        INVALID,
        CONFLICT
    }
}
