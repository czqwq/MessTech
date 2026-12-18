package com.MessTech.common.mixin.late;

import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.machine.hatch.MTPatternIntegrationCore;

import appeng.api.util.IInterfaceViewable;
import appeng.container.implementations.ContainerInterfaceTerminal;
import appeng.core.sync.packets.PacketInterfaceTerminalUpdate;
import appeng.helpers.InventoryAction;
import appeng.items.misc.ItemEncodedPattern;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

@Mixin(value = ContainerInterfaceTerminal.class, remap = false)
public abstract class MixinInterfaceTerminal_PatternCore {

    @Shadow
    @Final
    private Map<IInterfaceViewable, MixinInterfaceTracker_PatternCore> tracked;

    @Shadow
    @Final
    private Map<Long, MixinInterfaceTracker_PatternCore> trackedById;

    // AE sends slot clicks to the actor only. Merge other edits into each viewer's own update packet.
    @Inject(method = "updateList", at = @At("RETURN"), cancellable = true)
    private void messtech$trackCores(CallbackInfoReturnable<PacketInterfaceTerminalUpdate> cir) {
        ContainerInterfaceTerminal terminal = (ContainerInterfaceTerminal) (Object) this;
        PacketInterfaceTerminalUpdate update = cir.getReturnValue();
        for (var entry : tracked.entrySet()) {
            if (!(entry.getKey() instanceof MTPatternIntegrationCore core)) continue;
            var tracker = entry.getValue();
            int[] indices = core.collectTerminalChanges(terminal, tracker.messtech$numSlots());
            if (indices == null) continue;
            NBTTagList items = new NBTTagList();
            for (int slot : indices) {
                ItemStack pattern = core.getStackInSlot(slot);
                NBTTagCompound tag = new NBTTagCompound();
                if (pattern != null) pattern.writeToNBT(tag);
                items.appendTag(tag);
            }
            if (update == null) update = new PacketInterfaceTerminalUpdate();
            update.addOverwriteEntry(tracker.messtech$id())
                .setItems(indices, items);
        }
        if (update != cir.getReturnValue()) cir.setReturnValue(update);
    }

    @Inject(method = "doAction", at = @At("HEAD"), cancellable = true)
    private void messtech$coreAction(EntityPlayerMP player, InventoryAction action, int slot, long id,
        CallbackInfo ci) {
        var tracker = trackedById.get(id);
        if (tracker == null || !(tracker.messtech$patterns() instanceof IGregTechTileEntity base)
            || !(base.getMetaTileEntity() instanceof MTPatternIntegrationCore core)) return;
        ContainerInterfaceTerminal terminal = (ContainerInterfaceTerminal) (Object) this;
        int visible = tracker.messtech$numSlots();
        // MOVE_REGION walks the entire physical inventory. Only allow it when all occupied slots are visible.
        if (base.isDead() || tracked.get(core) != tracker
            || slot < 0
            || slot >= visible
            || core.numSlots() != visible
            || core.hasPendingTerminalChange(terminal, slot, action == InventoryAction.MOVE_REGION)) {
            terminal.scheduleUpdate();
            ci.cancel();
            return;
        }
        if (action == InventoryAction.MULTIPLY_PATTERN || action == InventoryAction.DIVIDE_PATTERN) {
            ci.cancel();
            ItemStack hand = player.inventory.getItemStack();
            if (hand == null || hand.getItem() instanceof ItemEncodedPattern) {
                core.scaleFromTerminal(player, slot, action == InventoryAction.DIVIDE_PATTERN);
            }
        }
    }
}
