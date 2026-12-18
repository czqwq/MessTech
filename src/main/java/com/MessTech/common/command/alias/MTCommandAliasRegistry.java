package com.MessTech.common.command.alias;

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

import net.minecraft.command.CommandException;
import net.minecraft.command.CommandHandler;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandManager;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.server.MinecraftServer;

import com.MessTech.init.MessTech;

/**
 * The CommandAlias port's shared registry.
 * <p>
 * The standalone mod stores one {@code alias | command} pair per line in {@code config/commandaliases.txt}, registers
 * every alias as a top-level command and lets {@code /addAlias} append more entries. 1.7.10's command manager has no
 * Brigadier tree, so aliases that share their first word are served by one {@link MTCommandAliasRoot}; the root and the
 * remaining arguments are matched here. The command names stay top-level, exactly as in the source mod.
 */
public final class MTCommandAliasRegistry {

    private static final File CONFIG_FILE = new File("config/commandaliases.txt");
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();
    private static final int MAX_EXPANSION_DEPTH = 16;
    private static final ThreadLocal<Set<String>> EXPANDING = ThreadLocal.withInitial(LinkedHashSet::new);

    private MTCommandAliasRegistry() {}

    /**
     * Reads the file and registers {@code /addAlias} plus one command object per alias root. This runs at
     * {@code FMLServerStartedEvent}, after every mod's normal command registration, so all root conflicts can be seen.
     */
    public static void registerCommands(MinecraftServer server) {
        readAliases();
        final ICommandManager manager = server == null ? null : server.getCommandManager();
        if (hasRootConflict(manager, "addAlias")) {
            MessTech.MT_LOG.warn("Skipping /addAlias because another command already uses that name");
        } else {
            registerCommand(manager, new MTCommandAddAlias());
        }

        for (String root : aliasRoots()) {
            if (hasRootConflict(manager, root)) {
                MessTech.MT_LOG.warn("Skipping command alias root /{} because another command already uses it", root);
                continue;
            }
            registerCommand(manager, new MTCommandAliasRoot(root));
        }
    }

    /** Adds or replaces an alias, persists it and makes a new root available without waiting for a restart. */
    public static AddResult addAlias(MinecraftServer server, String alias, String command) {
        final String normalizedAlias = normalizeAlias(alias);
        final String normalizedCommand = command == null ? "" : command.trim();
        if (normalizedAlias.isEmpty() || normalizedCommand.isEmpty()) return AddResult.INVALID;

        final String root = firstToken(normalizedAlias);
        final ICommandManager manager = server == null ? null : server.getCommandManager();
        if (hasRootConflict(manager, root)) return AddResult.CONFLICT;

        ALIASES.put(normalizedAlias, normalizedCommand);
        writeAliases();
        registerRoot(manager, root);
        return AddResult.ADDED;
    }

    /** Executes the alias selected by the already-consumed root command. */
    public static void execute(ICommandSender sender, String root, String[] args) {
        final String input = join(root, args).trim();
        final String alias = findAlias(input);
        if (alias == null) throw new WrongUsageException("command.alias.usage", root);

        final String remaining = input.substring(alias.length())
            .trim();
        final String command = expandCommand(ALIASES.get(alias), tokenize(remaining));
        final MinecraftServer server = MinecraftServer.getServer();
        if (server != null) dispatch(
            alias,
            () -> server.getCommandManager()
                .executeCommand(sender, command));
    }

    static void dispatch(String alias, Runnable command) {
        Set<String> chain = EXPANDING.get();
        if (chain.size() >= MAX_EXPANSION_DEPTH || !chain.add(alias))
            throw new CommandException("command.addalias.recursive");
        try {
            command.run();
        } finally {
            chain.remove(alias);
            if (chain.isEmpty()) EXPANDING.remove();
        }
    }

    /** Suggests the next word of a configured alias, matching Brigadier's literal tree as closely as 1.7.10 can. */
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

    private static Set<String> aliasRoots() {
        final Set<String> roots = new LinkedHashSet<>();
        for (String alias : ALIASES.keySet()) roots.add(firstToken(alias));
        return roots;
    }

    private static void registerRoot(ICommandManager manager, String root) {
        if (hasRootConflict(manager, root)) return;
        registerCommand(manager, new MTCommandAliasRoot(root));
    }

    private static void registerCommand(ICommandManager manager, ICommand command) {
        if (!(manager instanceof CommandHandler)) {
            MessTech.MT_LOG.warn("Could not register command /{} on this command manager", command.getCommandName());
            return;
        }
        if (!manager.getCommands()
            .containsKey(command.getCommandName())) {
            ((CommandHandler) manager).registerCommand(command);
        }
    }

    private static boolean hasRootConflict(ICommandManager manager, String root) {
        if (manager == null) return false;
        final ICommand existing = manager.getCommands()
            .get(root);
        return existing != null && !(existing instanceof MTCommandAliasRoot);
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
            MessTech.MT_LOG.error("Failed to read command aliases from " + CONFIG_FILE, e);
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
            MessTech.MT_LOG.error("Failed to write command aliases to " + CONFIG_FILE, e);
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
