package com.MessTech.common.machine.steam;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;

import com.mojang.authlib.GameProfile;

/** GT-style wireless steam controls. Only administrators may grant access to someone else's steam. */
public final class MTSteamCommand extends CommandBase {

    private static final String NAME = "mt_steam_network";
    private static final String KEY = "command.mt_steam_network.";
    private static final String USAGE = KEY + "usage";

    @Override
    public String getCommandName() {
        return NAME;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return StatCollector.translateToLocal(USAGE);
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        // Vanilla 1.7.10 denies even level-zero custom commands to non-operators.
        return sender instanceof EntityPlayerMP || isAdmin(sender);
    }

    private static boolean isAdmin(ICommandSender sender) {
        return sender.canCommandSenderUseCommand(2, NAME);
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0) throw new WrongUsageException(USAGE);
        MTSteamNetworkSavedData data = MTSteamNetworkSavedData.get();
        if (data == null) throw new CommandException(KEY + "unavailable");
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "display" -> {
                if (args.length > 2) throw new WrongUsageException(USAGE);
                UUID player = args.length == 1 ? getCommandSenderAsPlayer(sender).getUniqueID()
                    : playerId(sender, args[1]);
                display(sender, data, player);
            }
            case "join" -> {
                if (args.length != 2 && args.length != 3) throw new WrongUsageException(USAGE);
                UUID player = args.length == 2 ? getCommandSenderAsPlayer(sender).getUniqueID()
                    : playerId(sender, args[1]);
                UUID target = playerId(sender, args[args.length - 1]);
                if (!data.join(player, target)) throw new CommandException(KEY + "guests");
                sender.addChatMessage(
                    new ChatComponentTranslation(
                        KEY + (player.equals(target) ? "left" : "joined"),
                        playerName(player),
                        playerName(data.networkOf(player))));
                display(sender, data, player);
            }
            case "add", "set" -> {
                if (!isAdmin(sender)) throw new CommandException("commands.generic.permission");
                if (args.length != 3) throw new WrongUsageException(USAGE);
                UUID player = playerId(sender, args[1]);
                BigInteger litres;
                try {
                    litres = new BigInteger(args[2]);
                } catch (NumberFormatException ignored) {
                    throw new CommandException(KEY + "integer");
                }
                boolean success = "add".equals(action) ? data.adjust(player, litres) : data.setBalance(player, litres);
                if (!success) throw new CommandException(KEY + "negative");
                display(sender, data, player);
            }
            default -> throw new WrongUsageException(USAGE);
        }
    }

    private static void display(ICommandSender sender, MTSteamNetworkSavedData data, UUID player) {
        sender.addChatMessage(
            new ChatComponentTranslation(
                KEY + "display",
                playerName(player),
                playerName(data.networkOf(player)),
                String.format(Locale.ROOT, "%,d", data.balance(player))));
    }

    /** A non-operator can only select their own identity, even as the second argument of join. */
    private static UUID playerId(ICommandSender sender, String name) {
        if (!isAdmin(sender)) {
            EntityPlayerMP self = getCommandSenderAsPlayer(sender);
            if (self.getCommandSenderName()
                .equalsIgnoreCase(name)
                || self.getUniqueID()
                    .toString()
                    .equalsIgnoreCase(name))
                return self.getUniqueID();
            throw new CommandException("commands.generic.permission");
        }
        // An offline player can be selected by UUID, without creating an account for a misspelled username.
        if (name.length() == 36) {
            try {
                UUID id = UUID.fromString(name);
                if (id.toString()
                    .equalsIgnoreCase(name)) return id;
            } catch (IllegalArgumentException ignored) {
                throw new CommandException(KEY + "player");
            }
        }
        return getPlayer(sender, name).getUniqueID();
    }

    private static String playerName(UUID player) {
        GameProfile profile = MinecraftServer.getServer()
            .func_152358_ax()
            .func_152652_a(player);
        return profile == null || profile.getName() == null ? player.toString() : profile.getName();
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        boolean admin = isAdmin(sender);
        if (args.length == 1) {
            return admin ? getListOfStringsMatchingLastWord(args, "display", "join", "add", "set")
                : getListOfStringsMatchingLastWord(args, "display", "join");
        }
        if (args.length == 2 || (args.length == 3 && "join".equalsIgnoreCase(args[0]))) {
            return admin ? getListOfStringsMatchingLastWord(
                args,
                MinecraftServer.getServer()
                    .getAllUsernames())
                : getListOfStringsMatchingLastWord(args, sender.getCommandSenderName());
        }
        return null;
    }
}
