package com.MessTech.common.machine.AIC.assembly;

import static gregtech.api.util.GTRecipeConstants.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import bartworks.API.recipe.BartWorksRecipeMaps;
import goodgenerator.blocks.tileEntity.MTEPreciseAssembler;
import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.ICleanroom;
import gregtech.api.interfaces.ICleanroomReceiver;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.RecipeMetadataKey;
import gregtech.api.recipe.metadata.CentrifugeRecipeKey;
import gregtech.api.recipe.metadata.PurificationPlantBaseChanceKey;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.recipe.Sievert;
import gregtech.common.tileentities.machines.multi.MTEIndustrialCentrifuge;
import gregtech.common.tileentities.machines.multi.MTENaquadahFuelRefinery;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitBase;
import gtPlusPlus.core.block.ModBlocks;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.MTEIndustrialCentrifugeLegacy;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.chemplant.MTEChemicalPlant;
import kubatech.tileentity.gregtech.multiblock.MTEDEFusionCrafter;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;
import tectech.thing.metaTileEntity.multi.godforge.MTEPlasmaModule;

/** Admission rules follow the source machine and TST's BottledChaosRecipeSupport.sourceRequirements. */
public final class AssemblyRecipeConditions {

    private static final Map<AssemblyMachineCatalog.Configuration, Map<String, Integer>> TIERS = new WeakHashMap<>();

    private static final Set<RecipeMetadataKey<?>> SUPPORTED = Set.of(
        COIL_HEAT,
        GLASS,
        SIEVERT,
        FUSION_THRESHOLD,
        CLEANROOM,
        LOW_GRAVITY,
        CHEMPLANT_CASING_TIER,
        PRECISE_ASSEMBLER_CASING_TIER,
        NFR_COIL_TIER,
        COMPRESSION_TIER,
        QFT_CATALYST,
        QFT_FOCUS_TIER,
        DEFC_CASING_TIER,
        CentrifugeRecipeKey.INSTANCE,
        RECYCLE,
        MATERIAL,
        OREDICT_INPUT,
        ADDITIVE_AMOUNT,
        SKIP_CELL_RECIPE_GENERATION,
        NO_GAS,
        NO_GAS_CIRCUIT_CONFIG);

    private AssemblyRecipeConditions() {}

    public static boolean permits(AssemblyMachineCatalog.Configuration machine, String pool, GTRecipe recipe) {
        return failure(machine, pool, recipe).isEmpty();
    }

    public static boolean permitsDebug(String pool, GTRecipe recipe) {
        // Debug modules bypass structure requirements, but still need a computable material balance.
        return AssemblyWorkflow.ordinaryRecipe(recipe)
            && AssemblyPurification.supported(RecipeMap.ALL_RECIPE_MAPS.get(pool), recipe);
    }

    public static String failure(AssemblyMachineCatalog.Configuration machine, String poolName, GTRecipe recipe) {
        if (!AssemblyWorkflow.ordinaryRecipe(recipe)) return "recipe";
        RecipeMap<?> pool = RecipeMap.ALL_RECIPE_MAPS.get(poolName);
        if (!AssemblyPurification.supported(pool, recipe)) return "purification";
        String type = machine.machine()
            .getClass()
            .getSimpleName();
        for (var entry : recipe.getMetadataStorage()
            .getEntries()) {
            if (entry.getKey() == PurificationPlantBaseChanceKey.INSTANCE
                && machine.machine() instanceof MTEPurificationUnitBase<?>) continue;
            if ((entry.getKey() == FOG_PLASMA_TIER || entry.getKey() == FOG_PLASMA_MULTISTEP)
                && machine.machine() instanceof MTEPlasmaModule) continue;
            if (!SUPPORTED.contains(entry.getKey())) return "metadata";
        }
        if (recipe.mEUt > machine.voltage()) return "voltage";
        Long ignition = recipe.getMetadata(FUSION_THRESHOLD);
        if (ignition != null && (pool != RecipeMaps.fusionRecipes || ignition < 0
            || AssemblyStructureBill.ignitionCapacity(machine.machine()) <= 0
            || ignition > AssemblyStructureBill.ignitionCapacity(machine.machine()))) return "ignition";
        Sievert radiation = recipe.getMetadata(SIEVERT);
        if (radiation != null && (pool != BartWorksRecipeMaps.bacterialVatRecipes || radiation.sievert < 0
            || !AssemblyStructureBill.bioVat(machine.machine()))) return "radiation";
        int heat = requiredHeat(pool, type, recipe);
        if (heat > machine.heat() && !(machine.machine() instanceof MTEBaseModule)
            && !AssemblyMachineAdapter.dynamic(machine)) return "heat";
        if (recipe.getMetadataOrDefault(GLASS, 0) > machine.glassTier()) return "glass";
        boolean dynamic = AssemblyMachineAdapter.dynamic(machine);
        int compression = dynamic ? Integer.MAX_VALUE
            : type.equals("MTEBlackHoleCompressor") ? 2 : type.equals("MTEHIPCompressor") ? 1 : 0;
        if (recipe.getMetadataOrDefault(COMPRESSION_TIER, 0) > compression) return "compression";
        if (recipe.getMetadataOrDefault(CentrifugeRecipeKey.INSTANCE, false)
            && (machine.machine() instanceof MTEIndustrialCentrifuge
                || machine.machine() instanceof MTEIndustrialCentrifugeLegacy))
            return "heavy";
        int chemicalTier = dynamic && type.equals("GT_TileEntity_IntensifyChemicalDistorter") ? Integer.MAX_VALUE
            : materialTier(machine, "chemical");
        int preciseTier = materialTier(machine, "precise");
        int refineryTier = materialTier(machine, "refinery");
        int quantumTier = materialTier(machine, "quantum");
        int draconicTier = materialTier(machine, "draconic");
        // MTEDEFusionCrafter.checkMachine also requires the second fusion casing above core tier three.
        if (machine.machine() instanceof MTEDEFusionCrafter && draconicTier > 3
            && machine.materials()
                .amount(AEItemStack.create(new ItemStack(GregTechAPI.sBlockCasings4, 1, 8))) == 0)
            return "tier";
        if (recipe.getMetadataOrDefault(CHEMPLANT_CASING_TIER, 0) > chemicalTier
            || recipe.getMetadataOrDefault(PRECISE_ASSEMBLER_CASING_TIER, 0) > preciseTier
            || recipe.getMetadataOrDefault(NFR_COIL_TIER, 0) > refineryTier
            || recipe.getMetadataOrDefault(DEFC_CASING_TIER, 0) > draconicTier) return "tier";
        // GTRecipeBuilder also writes these two metadata values to mSpecialValue. Only accept exact aliases.
        // The casing is checked above and the selected Godforge host is checked by AssemblyGodforge.bind.
        boolean tierAlias = (machine.machine() instanceof MTEDEFusionCrafter
            && recipe.mSpecialValue == recipe.getMetadataOrDefault(DEFC_CASING_TIER, 0))
            || (machine.machine() instanceof MTEPlasmaModule
                && recipe.mSpecialValue == recipe.getMetadataOrDefault(FOG_PLASMA_TIER, 0));
        if (recipe.mSpecialValue > 0 && heat == 0 && !tierAlias) {
            int required = recipe.mSpecialValue;
            if (recipe.getMetadata(COMPRESSION_TIER) != null) {
                if (required > compression) return "compression";
            } else if (pool == RecipeMaps.chemicalPlantRecipes) {
                if (required > chemicalTier) return "tier";
            } else if (type.equals("MTEPreciseAssembler")) {
                if (required > preciseTier) return "tier";
            } else if (type.equals("MTENaquadahFuelRefinery")) {
                if (required > refineryTier) return "tier";
            } else if (type.equals("MTEQuantumForceTransformer")) {
                if (required > quantumTier) return "tier";
            } else return "special";
        }
        if (recipe.mSpecialValue < 0 && recipe.mSpecialValue != -100
            && recipe.mSpecialValue != -200
            && recipe.mSpecialValue != -300) return "special";
        if (recipe.mSpecialItems != null && !(recipe.mSpecialItems instanceof ItemStack)) return "special";
        return "";
    }

    public static GTRecipe accountingRecipe(String pool, GTRecipe recipe) {
        RecipeMap<?> map = RecipeMap.ALL_RECIPE_MAPS.get(pool);
        if (AssemblyPurification.isPool(map)) return AssemblyPurification.accountingRecipe(map, recipe);
        if (map != RecipeMaps.quantumForceTransformerRecipes) return recipe;
        GTRecipe copy = recipe.copy();
        int chance = gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEQuantumForceTransformer
            .getBaseOutputChance(recipe);
        copy.mOutputChances = new int[copy.mOutputs.length];
        copy.mFluidOutputChances = new int[copy.mFluidOutputs.length];
        java.util.Arrays.fill(copy.mOutputChances, chance);
        java.util.Arrays.fill(copy.mFluidOutputChances, chance);
        return copy;
    }

    /** Keep native recipe identity intact; omit BoxPlusPlus-style NC/catalyst inputs only in the accounting copy. */
    public static GTRecipe accountingRecipe(String pool, GTRecipe recipe, boolean omitReusableInputs) {
        GTRecipe prepared = accountingRecipe(pool, recipe);
        if (!omitReusableInputs) return prepared;
        GTRecipe copy = prepared.copy();
        copy.mInputChances = new int[copy.mInputs.length];
        copy.mFluidInputChances = new int[copy.mFluidInputs.length];
        boolean chemicalPlant = RecipeMap.ALL_RECIPE_MAPS.get(pool) == RecipeMaps.chemicalPlantRecipes;
        for (int i = 0; i < copy.mInputs.length; i++) {
            ItemStack input = copy.mInputs[i];
            int chance = prepared.getInputChance(i);
            boolean reusable = input != null
                && (input.stackSize <= 0 || chance == 0 || chemicalPlant && MTEChemicalPlant.isCatalyst(input));
            copy.mInputChances[i] = reusable ? 0 : chance;
            if (reusable) copy.mInputs[i] = null;
        }
        for (int i = 0; i < copy.mFluidInputs.length; i++) {
            var input = copy.mFluidInputs[i];
            int chance = prepared.getFluidInputChance(i);
            boolean reusable = input != null && (input.amount <= 0 || chance == 0);
            copy.mFluidInputChances[i] = reusable ? 0 : chance;
            if (reusable) copy.mFluidInputs[i] = null;
        }
        return copy;
    }

    public static String environmentStamp(MetaTileEntity machine) {
        ICleanroomReceiver receiver = machine.getCapability(ICleanroomReceiver.class, ForgeDirection.UNKNOWN);
        ICleanroom room = receiver == null ? null : receiver.getCleanroom();
        return machine.getBaseMetaTileEntity()
            .getWorld().provider.dimensionId + "/"
            + (room != null && room.isValidCleanroom() && room.getCleanness() >= 10000);
    }

    /** The same packed block conversions used by the native machines and BottledChaosMachineParameters.Upgrades. */
    private static synchronized int materialTier(AssemblyMachineCatalog.Configuration configuration, String kind) {
        Map<String, Integer> tiers = TIERS.computeIfAbsent(configuration, ignored -> new HashMap<>());
        if (tiers.containsKey(kind)) return tiers.get(kind);
        int result = 0;
        for (var resource : configuration.materials()
            .stacks()) {
            ItemStack stack = ((IAEItemStack) resource).getItemStack();
            Block block = Block.getBlockFromItem(stack.getItem());
            int meta = stack.getItemDamage();
            switch (kind) {
                case "chemical" -> {
                    if (block == ModBlocks.blockCustomMachineCasings && meta >= 0 && meta <= 3)
                        result = Math.max(result, new int[] { 0, 2, 6, 7 }[meta]);
                    if (block == GregTechAPI.sBlockCasings2 && meta == 0) result = Math.max(result, 1);
                    if (block == GregTechAPI.sBlockCasings4 && meta >= 0 && meta <= 2)
                        result = Math.max(result, new int[] { 5, 3, 4 }[meta]);
                }
                case "precise" -> {
                    Integer tier = MTEPreciseAssembler.getCasingBlockTier(block, meta);
                    if (tier != null) result = Math.max(result, tier + 1);
                }
                case "refinery" -> {
                    Integer tier = MTENaquadahFuelRefinery.fieldCoilTierConverter()
                        .convert(block, meta);
                    if (tier != null) result = Math.max(result, tier);
                }
                case "quantum" -> {
                    if (block == ModBlocks.blockCasings5Misc && meta >= 7 && meta <= 10)
                        result = Math.max(result, meta - 6);
                }
                case "draconic" -> {
                    if (block == kubatech.loaders.BlockLoader.defcCasingBlock && meta >= 8 && meta <= 12)
                        result = Math.max(result, meta - 7);
                }
                default -> throw new IllegalArgumentException(kind);
            }
        }
        tiers.put(kind, result);
        return result;
    }

    public static AssemblyResources catalysts(GTRecipe recipe) {
        return catalysts(recipe, false);
    }

    public static AssemblyResources catalysts(GTRecipe recipe, boolean debug) {
        AssemblyResources catalysts = new AssemblyResources();
        for (int i = 0; i < recipe.mInputs.length; i++) {
            ItemStack input = recipe.mInputs[i];
            if (input != null && input.stackSize > 0 && recipe.getInputChance(i) == 0)
                catalysts.add(AEItemStack.create(input), input.stackSize);
        }
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            var input = recipe.mFluidInputs[i];
            if (input != null && input.amount > 0 && recipe.getFluidInputChance(i) == 0)
                catalysts.add(appeng.util.item.AEFluidStack.create(input), input.amount);
        }
        if (!debug) {
            if (recipe.mSpecialItems instanceof ItemStack special && catalysts.amount(AEItemStack.create(special)) == 0)
                catalysts.add(AEItemStack.create(special), 1);
            ItemStack quantumCatalyst = recipe.getMetadata(QFT_CATALYST);
            if (quantumCatalyst != null && catalysts.amount(AEItemStack.create(quantumCatalyst)) == 0) {
                catalysts.add(AEItemStack.create(quantumCatalyst), 1);
            }
        }
        return catalysts;
    }

    public static boolean environmentPermits(MetaTileEntity machine, GTRecipe recipe) {
        boolean cleanroom = recipe.getMetadataOrDefault(CLEANROOM, false) || recipe.mSpecialValue == -200
            || recipe.mSpecialValue == -300;
        boolean lowGravity = recipe.getMetadataOrDefault(LOW_GRAVITY, false) || recipe.mSpecialValue == -100
            || recipe.mSpecialValue == -300;
        if (cleanroom) {
            ICleanroomReceiver receiver = machine.getCapability(ICleanroomReceiver.class, ForgeDirection.UNKNOWN);
            ICleanroom room = receiver == null ? null : receiver.getCleanroom();
            if (room == null || !room.isValidCleanroom() || room.getCleanness() < 10000) return false;
        }
        return !lowGravity || MTEBasicMachine.isValidForLowGravity(
            recipe,
            machine.getBaseMetaTileEntity()
                .getWorld().provider.dimensionId);
    }

    public static NBTTagCompound signature(GTRecipe recipe) {
        NBTTagCompound tag = new NBTTagCompound();
        for (var entry : recipe.getMetadataStorage()
            .getEntries()) {
            Object value = entry.getValue();
            String key = entry.getKey()
                .toString();
            if (value instanceof ItemStack stack) tag.setTag(key, stack.writeToNBT(new NBTTagCompound()));
            else if (value instanceof Number number) tag.setString(key, number.toString());
            else if (value instanceof Boolean bool) tag.setBoolean(key, bool);
            else if (value instanceof Sievert radiation) {
                NBTTagCompound data = new NBTTagCompound();
                data.setInteger("sievert", radiation.sievert);
                data.setBoolean("exact", radiation.isExact);
                tag.setTag(key, data);
            } else tag.setString(key, String.valueOf(value));
        }
        if (recipe.mSpecialItems instanceof ItemStack special)
            tag.setTag("specialItem", special.writeToNBT(new NBTTagCompound()));
        return tag;
    }

    public static String describe(AssemblyMachineCatalog.Configuration machine, String pool, GTRecipe recipe) {
        String reason = failure(machine, pool, recipe);
        StringBuilder text = new StringBuilder(
            StatCollector
                .translateToLocalFormatted("aic.assembly.conditions.capacity", machine.heat(), machine.glassTier()));
        if (!reason.isEmpty()) text.append("\n§c")
            .append(StatCollector.translateToLocal("aic.assembly.condition." + reason));
        String type = machine.machine()
            .getClass()
            .getSimpleName();
        int heat = requiredHeat(RecipeMap.ALL_RECIPE_MAPS.get(pool), type, recipe);
        if (heat > 0) detail(text, "heat", heat, machine.heat());
        if ("heat".equals(reason)) detail(text, "heatHelp");
        if (machine.voltage() != Long.MAX_VALUE) detail(text, "voltage", recipe.mEUt, machine.voltage());
        Long ignition = recipe.getMetadata(FUSION_THRESHOLD);
        if (ignition != null)
            detail(text, "ignition", ignition, AssemblyStructureBill.ignitionCapacity(machine.machine()));
        Sievert radiation = recipe.getMetadata(SIEVERT);
        if (radiation != null) detail(text, radiation.isExact ? "exactRadiation" : "radiation", radiation.sievert);
        int glass = recipe.getMetadataOrDefault(GLASS, 0);
        if (glass > 0) detail(text, "glass", glass, machine.glassTier());
        tierDetail(text, recipe, CHEMPLANT_CASING_TIER, machine, "chemical");
        tierDetail(text, recipe, PRECISE_ASSEMBLER_CASING_TIER, machine, "precise");
        tierDetail(text, recipe, NFR_COIL_TIER, machine, "refinery");
        tierDetail(text, recipe, DEFC_CASING_TIER, machine, "draconic");
        int compression = recipe.getMetadataOrDefault(COMPRESSION_TIER, 0);
        if (compression > 0) detail(
            text,
            "compression",
            compression,
            type.equals("MTEBlackHoleCompressor") ? 2 : type.equals("MTEHIPCompressor") ? 1 : 0);
        if (recipe.getMetadataOrDefault(CLEANROOM, false) || recipe.mSpecialValue == -200
            || recipe.mSpecialValue == -300) detail(text, "cleanroom");
        if (recipe.getMetadataOrDefault(LOW_GRAVITY, false) || recipe.mSpecialValue == -100
            || recipe.mSpecialValue == -300) detail(text, "gravity");
        if (recipe.getMetadataOrDefault(CentrifugeRecipeKey.INSTANCE, false)) detail(text, "heavy");
        if (RecipeMap.ALL_RECIPE_MAPS.get(pool) == RecipeMaps.quantumForceTransformerRecipes)
            detail(text, "quantum", recipe.mSpecialValue, materialTier(machine, "quantum"));
        return text.toString();
    }

    static int requiredHeat(RecipeMap<?> pool, String type, GTRecipe recipe) {
        int heat = recipe.getMetadataOrDefault(COIL_HEAT, 0);
        if (pool == RecipeMaps.blastFurnaceRecipes || pool == RecipeMaps.vacuumFurnaceRecipes
            || pool == RecipeMaps.alloyBlastSmelterRecipes
            || pool == tectech.recipe.TecTechRecipeMaps.godforgeMoltenRecipes
            || type.contains("PlasmaForge")) heat = Math.max(heat, recipe.mSpecialValue);
        return heat;
    }

    private static void tierDetail(StringBuilder text, GTRecipe recipe, RecipeMetadataKey<Integer> key,
        AssemblyMachineCatalog.Configuration machine, String kind) {
        Integer required = recipe.getMetadata(key);
        if (required != null) detail(text, kind, required, materialTier(machine, kind));
    }

    private static void detail(StringBuilder text, String key, Object... args) {
        text.append("\n§7")
            .append(StatCollector.translateToLocalFormatted("aic.assembly.requirement." + key, args));
    }
}
