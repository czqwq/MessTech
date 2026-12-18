package com.MessTech.common.command.alias;

import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;

/** The source mod's top-level {@code /addAlias "<alias>" -> "<command>"} command. */
public class MTCommandAddAlias extends CommandBase {

    private static final String USAGE_KEY = "command.addalias.usage";

    @Override
    public String getCommandName() {
        return "addAlias";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return StatCollector.translateToLocal(USAGE_KEY);
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 4;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        final int arrow = indexOfArrow(args);
        if (arrow < 1 || arrow >= args.length - 1) throw new WrongUsageException(USAGE_KEY);

        final String alias = stripQuotes(join(args, 0, arrow));
        final String command = stripQuotes(join(args, arrow + 1, args.length));
        final MTCommandAliasRegistry.AddResult result = MTCommandAliasRegistry
            .addAlias(MinecraftServer.getServer(), alias, command);

        if (result == MTCommandAliasRegistry.AddResult.INVALID) throw new WrongUsageException(USAGE_KEY);
        if (result == MTCommandAliasRegistry.AddResult.CONFLICT) {
            sender.addChatMessage(new ChatComponentTranslation("command.addalias.conflict", firstToken(alias)));
            return;
        }

        sender.addChatMessage(new ChatComponentTranslation("command.addalias.added"));
        sender.addChatMessage(new ChatComponentTranslation("command.addalias.mapped", alias, command));
        sender.addChatMessage(new ChatComponentTranslation("command.addalias.active"));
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

    private static String firstToken(String alias) {
        final String trimmed = alias.trim();
        final int space = trimmed.indexOf(' ');
        return space < 0 ? trimmed : trimmed.substring(0, space);
    }
}
