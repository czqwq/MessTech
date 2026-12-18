package com.MessTech.common.nei;

import net.minecraft.nbt.NBTTagCompound;

import com.MessTech.common.pattern.MachinePatternMetadata;

import codechicken.nei.recipe.IRecipeHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.util.GTUtility;
import gregtech.nei.GTNEIDefaultHandler;

/** Read the original recipe: NEI transfer omits zero-sized selector circuits from consumable inputs. */
@SideOnly(Side.CLIENT)
public final class MachinePatternRecipeSource {

    private MachinePatternRecipeSource() {}

    public static void write(NBTTagCompound tag, IRecipeHandler handler, int index) {
        tag.setString(MachinePatternMetadata.KEY, "");
        tag.setInteger(MachinePatternMetadata.CIRCUIT_KEY, MachinePatternMetadata.UNKNOWN_CIRCUIT);
        if (!(handler instanceof GTNEIDefaultHandler gt) || index < 0
            || index >= gt.arecipes.size()
            || !(gt.arecipes.get(index) instanceof GTNEIDefaultHandler.CachedDefaultRecipe cached)) return;
        tag.setString(MachinePatternMetadata.KEY, gt.getRecipeMap().unlocalizedName);
        int required = MachinePatternMetadata.NO_CIRCUIT;
        for (var input : cached.mRecipe.mInputs) {
            if (input == null || input.stackSize != 0 || !GTUtility.isAnyIntegratedCircuit(input)) continue;
            int number = input.getItemDamage();
            if (required >= 0 && required != number) {
                required = MachinePatternMetadata.UNKNOWN_CIRCUIT;
                break;
            }
            required = number;
        }
        tag.setInteger(MachinePatternMetadata.CIRCUIT_KEY, required);
    }
}
