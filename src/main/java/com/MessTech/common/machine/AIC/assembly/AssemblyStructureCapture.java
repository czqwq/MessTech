package com.MessTech.common.machine.AIC.assembly;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;

import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;

/** Captures native construct calls without placing blocks, spawning hints or touching a real world. */
public final class AssemblyStructureCapture {

    public record Piece(String name, ItemStack trigger, int a, int b, int c) {}

    private record Capture(Object machine, List<Piece> pieces) {}

    private static final ThreadLocal<Capture> CURRENT = new ThreadLocal<>();

    private AssemblyStructureCapture() {}

    public static List<Piece> capture(MTEEnhancedMultiBlockBase<?> machine, ItemStack trigger) {
        if (CURRENT.get() != null) throw new IllegalStateException("Nested structure capture");
        Capture capture = new Capture(machine, new ArrayList<>());
        CURRENT.set(capture);
        try {
            machine.construct(trigger.copy(), false);
            if (capture.pieces.isEmpty()) throw new IllegalArgumentException("No native construct pieces");
            return List.copyOf(capture.pieces);
        } finally {
            CURRENT.remove();
        }
    }

    public static boolean record(Object machine, String name, ItemStack trigger, int a, int b, int c) {
        Capture capture = CURRENT.get();
        if (capture == null || capture.machine != machine) return false;
        capture.pieces.add(new Piece(name, trigger.copy(), a, b, c));
        return true;
    }
}
