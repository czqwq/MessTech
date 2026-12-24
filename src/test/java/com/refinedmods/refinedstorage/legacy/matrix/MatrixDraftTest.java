package com.refinedmods.refinedstorage.legacy.matrix;

import static org.junit.Assert.*;

import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants.NBT;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;

public class MatrixDraftTest {

    @Test
    public void substitutionCycleIncludesDefaultAndStrictEvenWithoutOreAlternatives() {
        List<String> options = List.of("ingotCopper", "ingotAnyCopper");
        assertEquals("=", MatrixDraft.nextTag("", options, false));
        assertEquals("ingotCopper", MatrixDraft.nextTag("=", options, false));
        assertEquals("ingotAnyCopper", MatrixDraft.nextTag(null, options, true));
        assertEquals("ingotCopper", MatrixDraft.nextTag("ingotAnyCopper", options, true));
        assertNull(MatrixDraft.nextTag("ingotAnyCopper", options, false));
        assertNull(MatrixDraft.nextTag("staleOreDictionaryName", options, true));
        assertEquals("=", MatrixDraft.nextTag(null, List.of(), true));
        assertNull(MatrixDraft.nextTag("=", List.of(), true));
    }

    @Test
    public void lastPageOverrideSurvivesCountAndModeChangesButNeverLeaksIntoOutputs() {
        RSKey copper = RSKeyTest.sampleItem("example:copper");
        MatrixDraft draft = new MatrixDraft();
        int last = MatrixDraft.SIDE - 1;
        draft.processing = true;
        draft.set(last, new ResourceAmount(copper, 1));
        draft.tags[last] = "ingotCopper";
        draft.set(last, new ResourceAmount(copper, 16));
        draft.set(last + MatrixDraft.SIDE, new ResourceAmount(copper, 1));
        draft.processing = false;
        draft.clear();
        draft.processing = true;
        NBTTagCompound saved = draft.write();
        NBTTagCompound input = saved.getTagList("Inputs", NBT.TAG_COMPOUND)
            .getCompoundTagAt(0);
        assertEquals(last, input.getByte("Slot"));
        assertEquals(16, input.getLong("Count"));
        assertEquals("ingotCopper", input.getString("OreTag"));
        assertFalse(
            saved.getTagList("Outputs", NBT.TAG_COMPOUND)
                .getCompoundTagAt(0)
                .hasKey("OreTag"));
        draft.set(last, new ResourceAmount(RSKeyTest.sampleItem("example:iron"), 16));
        assertNull(draft.tags[last]);
        draft.tags[last] = "=";
        draft.set(last, null);
        assertNull(draft.tags[last]);
        assertFalse(draft.cycleTag(last, false));
        assertFalse(draft.cycleTag(-1, false));
        assertFalse(draft.cycleTag(last + MatrixDraft.SIDE, true));
    }
}
