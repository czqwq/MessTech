package com.MessTech.client.command.alias;

import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;

/** Client-only {@code /addAliasClient "<alias>" -> "<command>"} command. */
public class MTCommandAddAliasClient extends CommandBase {

    private static final String USAGE_KEY = "command.addaliasclient.usage";

    @Override
    public String getCommandName() {
        return "addAliasClient";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return StatCollector.translateToLocal(USAGE_KEY);
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        final int arrow = indexOfArrow(args);
        if (arrow < 1 || arrow >= args.length - 1) throw new WrongUsageException(USAGE_KEY);

        final String alias = stripQuotes(join(args, 0, arrow));
        final String command = stripQuotes(join(args, arrow + 1, args.length));
        final MTClientCommandAliasRegistry.AddResult result = MTClientCommandAliasRegistry.addAlias(alias, command);

        if (result == MTClientCommandAliasRegistry.AddResult.INVALID) throw new WrongUsageException(USAGE_KEY);
        if (result == MTClientCommandAliasRegistry.AddResult.CONFLICT) {
            sender.addChatMessage(new ChatComponentTranslation("command.addaliasclient.conflict", firstToken(alias)));
            return;
        }

        sender.addChatMessage(new ChatComponentTranslation("command.addaliasclient.added"));
        sender.addChatMessage(new ChatComponentTranslation("command.addaliasclient.mapped", alias, slash(command)));
        sender.addChatMessage(new ChatComponentTranslation("command.addaliasclient.active"));
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 2 && !"->".equals(args[1])) return getListOfStringsMatchingLastWord(args, "->");
        return null;
    }

    private static int indexOfArrow(String[] args) {
        for (int i = 0; i < args.length; i++) {
            if ("->".equals(args[i])) return i;
        }
        return -1;
    }

    private static String join(String[] args, int from, int to) {
        final StringBuilder builder = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (builder.length() > 0) builder.append(' ');
            builder.append(args[i]);
        }
        return builder.toString();
    }

    private static String stripQuotes(String value) {
        final String trimmed = value.trim();
        if (trimmed.length() >= 2) {
            final char first = trimmed.charAt(0);
            final char last = trimmed.charAt(trimmed.length() - 1);
            if ((first == '"' || first == '\'') && first == last) {
                return trimmed.substring(1, trimmed.length() - 1)
                    .trim();
            }
        }
        return trimmed;
    }

    private static String slash(String command) {
        return command.startsWith("/") ? command : "/" + command;
    }

    private static String firstToken(String alias) {
        final String normalized = alias.trim()
            .replaceAll("\\s+", " ");
        final int space = normalized.indexOf(' ');
        return space < 0 ? normalized : normalized.substring(0, space);
    }
}
