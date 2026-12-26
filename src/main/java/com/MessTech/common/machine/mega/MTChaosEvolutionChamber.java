package com.MessTech.common.machine.mega;

import static com.MessTech.common.machine.mega.MegaShape.EVOLUTION;
import static com.MessTech.common.machine.mega.MegaShape.MAIN;
import static net.minecraft.util.StatCollector.translateToLocal;

import java.util.Arrays;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import kubatech.tileentity.gregtech.multiblock.MTEExtremeEntityCrusher;

/**
 * An actual KubaTech controller. The mob registry, fake player, weapon and GUI inventory, peaceful, infernal and
 * ritual rules all belong to the parent. Only the structure and the conversion of a roll into a work cycle differ.
 */
public final class MTChaosEvolutionChamber extends MTEExtremeEntityCrusher {

    // MobHandlerLoader.MobEECRecipe costs 1920 EU/t. One native OC reaches the 20-tick floor for a normal mob.
    // 8x is required for infernals but still below the second native OC. Apply further OCs exactly once, below.
    private static final long MIN_POWER = 1920L * 4;
    private static final long SAMPLE_POWER = 1920L * INFERNAL_POWER_MULTIPLIER;
    private static final String PENDING = "mtEvolutionSample";

    private boolean sampling;
    private Sample pending;

    public MTChaosEvolutionChamber(int id, String name, String regionalName) {
        super(id, name, regionalName);
    }

    private MTChaosEvolutionChamber(String name) {
        super(name);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTChaosEvolutionChamber(mName);
    }

    private static final class Structure {

        static final IStructureDefinition<MTEExtremeEntityCrusher> DEFINITION = MegaStructures.evolution();
    }

    @Override
    public IStructureDefinition<MTEExtremeEntityCrusher> getStructureDefinition() {
        return Structure.DEFINITION;
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece(MAIN, EVOLUTION.horizontal, EVOLUTION.vertical, 0, errors)) return;
        checkHasAnyEnergy(errors);
        checkHasOutputBus(errors);
        checkHasOutputHatch(errors);
        if (errors.isEmpty()) checkRitualConnection();
    }

    @Override
    public void construct(ItemStack trigger, boolean hintsOnly) {
        buildPiece(MAIN, trigger, hintsOnly, EVOLUTION.horizontal, EVOLUTION.vertical, 0);
    }

    @Override
    public int survivalConstruct(ItemStack trigger, int budget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(MAIN, trigger, EVOLUTION.horizontal, EVOLUTION.vertical, 0, budget, env, false, true);
    }

    @Override
    public boolean getDefaultHasMaintenanceChecks() {
        return false;
    }

    @Override
    public boolean shouldCheckMaintenance() {
        return false;
    }

    @Override
    public boolean supportsVoidProtection() {
        return true;
    }

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return false;
    }

    @Override
    public boolean addInputBusToMachineList(IGregTechTileEntity tile, int casing) {
        // The parent moves a weapon out of a real inventory. Never let it take one from a stocking bus filter.
        if (tile == null || tile.getMetaTileEntity() instanceof MTEHatchInputBusME) return false;
        return super.addInputBusToMachineList(tile, casing);
    }

    @Override
    public long getMaxInputEu() {
        long available = super.getMaxInputEu();
        return sampling ? Math.min(available, SAMPLE_POWER) : available;
    }

    @Override
    public int getMaxParallelRecipes() {
        long base = pending == null ? MIN_POWER : pending.eut;
        int ticks = pending == null ? MIN_RECIPE_TIME : pending.ticks;
        MegaCycle cycle = MegaCycle.evolution(getMaxInputEu(), base, ticks, Integer.MAX_VALUE);
        return cycle == null ? 1 : cycle.parallel / MegaCycle.EEC_COPIES;
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        if (getBaseMetaTileEntity().isClientSide()) return CheckRecipeResultRegistry.NO_RECIPE;
        long available = getMaxInputEu();
        if (available < MIN_POWER) return CheckRecipeResultRegistry.insufficientPower(MIN_POWER);
        if (FluidRegistry.getFluid("xpjuice") == null) return CheckRecipeResultRegistry.NO_RECIPE;
        if (pending != null && !pending.matches(this)) pending = null;

        if (pending == null) {
            CheckRecipeResult result;
            // Keep native weapon cycling, enchantments, 16 independent batch rolls, XP and ritual handling together.
            sampling = true;
            try {
                result = super.checkProcessing();
            } finally {
                sampling = false;
            }
            if (!result.wasSuccessful()) return result;
            pending = new Sample(this);
            // The native roll has spent the weapon hit. Hold the roll, never start the native job as well.
            mMaxProgresstime = 0;
            lEUt = 0;
            mOutputItems = null;
            mOutputFluids = null;
            markDirty();
        }
        if (pending.eut > available) return CheckRecipeResultRegistry.insufficientPower(pending.eut);

        int limit = MegaOutput.limit(
            pending.items,
            Math.min(getTrueParallel() * MegaCycle.EEC_COPIES, Integer.MAX_VALUE / pending.xp.amount));
        CheckRecipeResult failure = CheckRecipeResultRegistry.POWER_OVERFLOW;
        while (limit >= MegaCycle.EEC_COPIES) {
            MegaCycle cycle = MegaCycle.evolution(available, pending.eut, pending.ticks, limit);
            if (cycle == null) break;
            limit = cycle.parallel - 1;
            FluidStack[] xp = { new FluidStack(pending.xp, pending.xp.amount * cycle.parallel) };
            if (!MegaOutput.fits(this, xp)) {
                failure = CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
                continue;
            }
            ItemStack[] items = MegaOutput.scale(pending.items, cycle.parallel);
            if (!MegaOutput.fits(this, items)) {
                failure = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
                continue;
            }
            mOutputItems = items;
            mOutputFluids = xp;
            lEUt = -cycle.eut;
            mMaxProgresstime = cycle.ticks;
            mEfficiency = mEfficiencyIncrease = 10000;
            pending = null;
            return CheckRecipeResultRegistry.SUCCESSFUL;
        }
        return failure;
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        if (pending != null) tag.setTag(PENDING, pending.save());
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        pending = tag.hasKey(PENDING) ? new Sample(tag.getCompoundTag(PENDING)) : null;
    }

    /** Retain one unscaled roll over a blocked output and chunk unload. No XP or drops are emitted before payment. */
    private static final class Sample {

        final ItemStack spawner;
        final ItemStack[] items;
        final FluidStack xp;
        final long eut;
        final int ticks;
        final int difficulty;
        final boolean ritual;

        Sample(MTChaosEvolutionChamber machine) {
            spawner = machine.getControllerSlot()
                .copy();
            items = machine.mOutputItems;
            xp = machine.mOutputFluids[0];
            eut = -machine.lEUt;
            ticks = machine.mMaxProgresstime;
            difficulty = machine.getBaseMetaTileEntity()
                .getWorld().difficultySetting.ordinal();
            ritual = machine.isRitualValid();
        }

        Sample(NBTTagCompound tag) {
            spawner = GTUtility.loadItem(tag, "spawner");
            items = GTUtility.loadItemList(tag.getTagList("outputs", 10))
                .toArray(new ItemStack[0]);
            xp = GTUtility.loadFluid(tag, "xp");
            eut = tag.getLong("eu");
            ticks = tag.getInteger("ticks");
            difficulty = tag.getInteger("difficulty");
            ritual = tag.getBoolean("ritual");
        }

        boolean matches(MTChaosEvolutionChamber machine) {
            return xp != null && xp.amount > 0
                && ticks > 0
                && eut > 0
                && GTUtility.areStacksEqual(spawner, machine.getControllerSlot())
                && difficulty == machine.getBaseMetaTileEntity()
                    .getWorld().difficultySetting.ordinal()
                && ritual == machine.checkRitualConnection();
        }

        NBTTagCompound save() {
            NBTTagCompound tag = new NBTTagCompound();
            GTUtility.saveItem(tag, "spawner", spawner);
            tag.setTag("outputs", GTUtility.saveItemList(Arrays.asList(items)));
            tag.setTag("xp", xp.writeToNBT(new NBTTagCompound()));
            tag.setLong("eu", eut);
            tag.setInteger("ticks", ticks);
            tag.setInteger("difficulty", difficulty);
            tag.setBoolean("ritual", ritual);
            return tag;
        }
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(translateToLocal("machine.chaosevolution.machinetype"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.desc"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.sample.header"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.sample.spawner"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.sample.weapon"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.sample.loot"))
            .addSeparator()
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.power.header"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.power.sample"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.power.overclock"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.power.hold"))
            .addSeparator()
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.details"))
            .addInfo(translateToLocal("machine.chaosevolution.tooltip.details.hint"))
            .beginStructureBlock(EVOLUTION.width, EVOLUTION.height, EVOLUTION.depth, false)
            .addController(translateToLocal("machine.mega.structure.controller"))
            .addEnergyHatch("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addInputBus("0+", translateToLocal("machine.mega.structure.ports"), 1)
            .addOutputBus("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addOutputHatch("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addStructureInfo(translateToLocal("machine.chaosevolution.tooltip.structure"))
            .toolTipFinisher();
        return tt;
    }
}
