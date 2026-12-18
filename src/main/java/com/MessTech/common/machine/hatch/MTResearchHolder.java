package com.MessTech.common.machine.hatch;

import static net.minecraft.util.StatCollector.translateToLocal;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.utils.item.ItemStackHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.slot.ModularSlot;
import com.cleanroommc.modularui.widgets.slot.PhantomItemSlot;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.common.gui.modularui.hatch.MTEHatchObjectHolderGui;
import tectech.thing.metaTileEntity.hatch.MTEHatchObjectHolder;

/** The original, lockable research input plus a separate ghost item for choosing the assembly-line output. */
public final class MTResearchHolder extends MTEHatchObjectHolder {

    private static final String FILTER_KEY = "mtResearchOutput";

    // Never expose the ghost through mInventory, automation or normal inventory drops.
    private final ItemStackHandler filter = new ItemStackHandler(1) {

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            ItemStack marker = stack == null ? null : stack.copy();
            if (marker != null) marker.stackSize = 1;
            super.setStackInSlot(slot, marker);
        }

        @Override
        protected void onContentsChanged(int slot) {
            IGregTechTileEntity base = getBaseMetaTileEntity();
            if (base != null && base.isServerSide()) {
                MTResearchHolder.this.markDirty();
                notifyWatchers();
            }
        }
    };

    public MTResearchHolder(int id, String name, String regionalName, int tier) {
        super(id, name, regionalName, tier);
    }

    private MTResearchHolder(String name, int tier, String[] description, ITexture[][][] textures) {
        super(name, tier, description, textures);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTResearchHolder(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public String[] getDescription() {
        return new String[] { translateToLocal("machine.researchholder.tooltip.1"),
            translateToLocal("machine.researchholder.tooltip.2") };
    }

    public ItemStack preferredOutput() {
        return filter.getStackInSlot(0);
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity base, int slot, ForgeDirection side, ItemStack stack) {
        return !base.isActive() && super.allowPullStack(base, slot, side, stack);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        writeFilter(tag);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        writeFilter(tag);
    }

    private void writeFilter(NBTTagCompound tag) {
        ItemStack marker = preferredOutput();
        if (marker == null) tag.removeTag(FILTER_KEY);
        else tag.setTag(FILTER_KEY, marker.writeToNBT(new NBTTagCompound()));
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        filter.setStackInSlot(
            0,
            tag.hasKey(FILTER_KEY, 10) ? ItemStack.loadItemStackFromNBT(tag.getCompoundTag(FILTER_KEY)) : null);
    }

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings settings) {
        return new MTEHatchObjectHolderGui(this) {

            @Override
            protected ParentWidget<?> createContentSection(ModularPanel panel, PanelSyncManager sync) {
                return super.createContentSection(panel, sync).child(
                    new PhantomItemSlot().slot(new ModularSlot(filter, 0))
                        .posRel(0.86f, 0.5f)
                        .background(GTGuiTextures.SLOT_ITEM_STANDARD, GTGuiTextures.OVERLAY_SLOT_FILTER)
                        .tooltip(t -> t.addLine(translateToLocal("machine.researchholder.filter"))));
            }
        }.build(data, syncManager, settings);
    }
}
