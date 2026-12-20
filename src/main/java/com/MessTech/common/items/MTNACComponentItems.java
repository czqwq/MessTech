package com.MessTech.common.items;

import java.util.Random;

import net.minecraft.item.ItemStack;

import gregtech.api.items.CircuitComponentFakeItem;
import gregtech.api.objects.XSTR;
import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitComponent;

/**
 * Conversion helpers between NAC fake CircuitComponent stacks and their real item forms: the original real item when
 * {@link CircuitComponent#realComponent} exists, {@link MTNACComponentItem} when the component only ever existed as a
 * fake item.
 */
public final class MTNACComponentItems {

    private MTNACComponentItems() {}

    public static ItemStack getRealItemStack(CircuitComponent component, int amount) {
        if (component == null || amount <= 0) return null;
        // The "packet" is a physical, holdable item; every CircuitComponent has one of these forms.
        if (MTNACComponentItem.INSTANCE != null) {
            return MTNACComponentItem.getStack(component, amount);
        }
        // Fallback: the hidden fake item, so the mapping still means something in early registration.
        return component.getFakeStack(amount);
    }

    public static ItemStack getFakeStack(ItemStack realStack) {
        if (realStack == null) return null;
        CircuitComponent component = getComponent(realStack);
        if (component == null) return null;
        return component.getFakeStack(realStack.stackSize);
    }

    /** Do not interpret an unrelated item's damage value as a component ID. */
    public static CircuitComponent getPacketComponent(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return null;
        if (stack.getItem() != CircuitComponentFakeItem.INSTANCE && !MTNACComponentItem.isStackOfThis(stack))
            return null;
        return CircuitComponent.tryGetFromFakeStack(stack);
    }

    /** The matrix rolls once per output stack, after scaling and splitting the batch and before saving the task. */
    public static void rollMatrixOutputs(ItemStack[] outputs) {
        for (int i = 0; i < outputs.length; i++) {
            ItemStack stack = outputs[i];
            CircuitComponent main = getPacketComponent(stack);
            if (main == null || stack.stackSize <= 0) continue;
            CircuitComponent result = chooseMatrixOutput(
                main,
                main.xorResult,
                main.xorSuccessChance,
                XSTR.XSTR_INSTANCE);
            if (result != main) outputs[i] = getRealItemStack(result, stack.stackSize);
        }
    }

    static <T> T chooseMatrixOutput(T main, T rework, int successChance, Random random) {
        return rework == null || random.nextInt(10000) < successChance ? main : rework;
    }

    public static CircuitComponent getComponent(ItemStack stack) {
        if (stack == null) return null;
        CircuitComponent packet = getPacketComponent(stack);
        if (packet != null) return packet;
        // Also accept original real item forms by looking up every component.
        for (CircuitComponent component : CircuitComponent.VALUES) {
            if (component.realComponent == null) continue;
            ItemStack real = component.realComponent.get();
            if (real != null && real.isItemEqual(stack)) {
                return component;
            }
        }
        return null;
    }

    public static boolean isRealItemForm(ItemStack stack) {
        if (stack == null) return false;
        if (MTNACComponentItem.isStackOfThis(stack)) return true;
        for (CircuitComponent component : CircuitComponent.VALUES) {
            if (component.realComponent == null) continue;
            ItemStack real = component.realComponent.get();
            if (real != null && real.isItemEqual(stack)) return true;
        }
        return false;
    }
}
