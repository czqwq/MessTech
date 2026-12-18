package com.MessTech.client.command.alias;

import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.StatCollector;

/** A client-only command root whose concrete alias is selected by {@link MTClientCommandAliasRegistry}. */
public class MTCommandClientAliasRoot extends CommandBase {

    private static final String USAGE_KEY = "command.clientalias.usage";

    private final String root;

    public MTCommandClientAliasRoot(String root) {
        this.root = root;
    }

    @Override
    public String getCommandName() {
        return root;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return StatCollector.translateToLocalFormatted(USAGE_KEY, root);
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        MTClientCommandAliasRegistry.execute(sender, root, args);
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        return MTClientCommandAliasRegistry.tabCompletion(root, args);
    }
}
