package com.MessTech.common.items;

import java.lang.ref.WeakReference;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;

import com.MessTech.common.machine.AIC.assembly.AssemblyResources;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.items.misc.ItemEncodedPattern;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Long-count patterns used by both the uplink's virtual provider and physical bus/CRIB pattern export. */
public final class MTItemAssemblyPattern extends ItemEncodedPattern {

    public MTItemAssemblyPattern() {
        setUnlocalizedName("messtech.assemblyPattern");
        setTextureName("appliedenergistics2:ItemEncodedPattern");
        setMaxStackSize(1);
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addCheckedInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean moreInfo) {
        int start = lines.size();
        super.addCheckedInformation(stack, player, lines, moreInfo);
        // Keep AE's preview/tooltip behavior, using GT's unit for this item's fluid quantities.
        for (int i = start; i < lines.size(); i++) {
            lines.set(
                i,
                lines.get(i)
                    .replace(EnumChatFormatting.WHITE + "mB ", EnumChatFormatting.WHITE + "L "));
        }
    }

    public static ItemStack create(NBTTagCompound identity, AssemblyResources inputs, AssemblyResources outputs) {
        ItemStack stack = new ItemStack(MTItems.assemblyPattern);
        NBTTagCompound tag = (NBTTagCompound) identity.copy();
        tag.setTag("inputs", inputs.write());
        tag.setTag("outputs", outputs.write());
        stack.setTagCompound(tag);
        return stack;
    }

    @Override
    public ICraftingPatternDetails getPatternForItem(ItemStack stack, World world) {
        if (stack == null || !stack.hasTagCompound()) return null;
        try {
            return new Details(stack);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static final class Details implements ICraftingPatternDetails {

        private final ItemStack pattern;
        private final IAEStack<?>[] inputs;
        private final IAEStack<?>[] outputs;
        private final int patternHash;
        private WeakReference<Details> equalPeer;
        private WeakReference<Details> previousPeer;
        private int priority;

        private Details(ItemStack stack) {
            pattern = stack.copy();
            patternHash = pattern.getTagCompound()
                .hashCode();
            inputs = AssemblyResources.read(
                stack.getTagCompound()
                    .getTagList("inputs", 10))
                .stacks()
                .toArray(new IAEStack<?>[0]);
            outputs = AssemblyResources.read(
                stack.getTagCompound()
                    .getTagList("outputs", 10))
                .stacks()
                .toArray(new IAEStack<?>[0]);
            if (inputs.length == 0 || outputs.length == 0) throw new IllegalArgumentException("Empty assembly pattern");
        }

        private IAEStack<?>[] copy(IAEStack<?>[] stacks) {
            IAEStack<?>[] copy = new IAEStack<?>[stacks.length];
            for (int i = 0; i < copy.length; i++) copy[i] = stacks[i].copy();
            return copy;
        }

        private IAEItemStack[] items(IAEStack<?>[] stacks) {
            return java.util.Arrays.stream(stacks)
                .filter(IAEItemStack.class::isInstance)
                .map(stack -> (IAEItemStack) stack.copy())
                .toArray(IAEItemStack[]::new);
        }

        @Override
        public ItemStack getPattern() {
            return pattern.copy();
        }

        @Override
        public boolean isValidItemForSlot(int slot, ItemStack stack, World world) {
            return false;
        }

        @Override
        public boolean isCraftable() {
            return false;
        }

        @Override
        public boolean canSubstitute() {
            return false;
        }

        @Override
        public boolean canBeSubstitute() {
            return false;
        }

        @Override
        public IAEStack<?>[] getAEInputs() {
            return copy(inputs);
        }

        @Override
        public IAEStack<?>[] getAEOutputs() {
            return copy(outputs);
        }

        @Override
        public IAEStack<?>[] getCondensedAEInputs() {
            return copy(inputs);
        }

        @Override
        public IAEStack<?>[] getCondensedAEOutputs() {
            return copy(outputs);
        }

        @Override
        public IAEItemStack[] getInputs() {
            return items(inputs);
        }

        @Override
        public IAEItemStack[] getOutputs() {
            return items(outputs);
        }

        @Override
        public IAEItemStack[] getCondensedInputs() {
            return items(inputs);
        }

        @Override
        public IAEItemStack[] getCondensedOutputs() {
            return items(outputs);
        }

        @Override
        public ItemStack getOutput(InventoryCrafting inventory, World world) {
            return null;
        }

        @Override
        public int getPriority() {
            return priority;
        }

        @Override
        public void setPriority(int priority) {
            this.priority = priority;
        }

        @Override
        public int hashCode() {
            return patternHash;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof Details details) || patternHash != details.patternHash) return false;
            // A restored CPU and its provider can hold distinct decoders for the same immutable pattern.
            // Cache their exact comparison without retaining old workflow graphs across provider refreshes.
            if ((equalPeer != null && equalPeer.get() == details)
                || (previousPeer != null && previousPeer.get() == details)) return true;
            if (!ItemStack.areItemStacksEqual(pattern, details.pattern)) return false;
            previousPeer = equalPeer;
            equalPeer = new WeakReference<>(details);
            return true;
        }
    }
}
