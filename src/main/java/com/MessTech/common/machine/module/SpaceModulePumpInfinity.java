package com.MessTech.common.machine.module;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;
import static gregtech.common.misc.WirelessNetworkManager.getUserEU;

import java.math.BigInteger;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.NotNull;

import com.MessTech.common.gui.module.SpaceModulePumpInfinityGui;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;

import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.AEFluidStack;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.IOutputHatch;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.tileentities.machines.RecipeCheckReason;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;
import gtnhintergalactic.recipe.SpacePumpingRecipes;
import gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator;
import tectech.thing.metaTileEntity.multi.base.render.TTRenderedExtendedFacingTexture;

public class SpaceModulePumpInfinity extends SpaceModuleInfinityBase<SpaceModulePumpInfinity> {

    public static final int PARALLEL_RECIPES = 4;
    private static final int MAX_PARALLEL = 1_000_000;
    private static final int MAX_BATCH_SIZE = 128;
    private static final int TICKS_PER_BATCH = 20;

    private final int[] planetTypes = { 1, 1, 1, 1 };
    private final int[] gasTypes = { 1, 1, 1, 1 };
    private final int[] parallels = { 1, 1, 1, 1 };
    private int batchSize = 1;

    private record PumpOutput(FluidStack fluid, long amount) {}

    public record OutputPreview(FluidStack fluid, long amount, boolean pending) {}

    private final PumpOutput[] runningOutputs = new PumpOutput[PARALLEL_RECIPES];
    private final PumpOutput[] pendingOutputs = new PumpOutput[PARALLEL_RECIPES];
    private int pumpDuration;

    public SpaceModulePumpInfinity(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public SpaceModulePumpInfinity(String aName) {
        super(aName);
    }

    public int getPlanetType(int index) {
        return planetTypes[Math.clamp(index, 0, PARALLEL_RECIPES - 1)];
    }

    public void setPlanetType(int index, int value) {
        planetTypes[Math.clamp(index, 0, PARALLEL_RECIPES - 1)] = Math.max(1, value);
    }

    public int getGasType(int index) {
        return gasTypes[Math.clamp(index, 0, PARALLEL_RECIPES - 1)];
    }

    public void setGasType(int index, int value) {
        gasTypes[Math.clamp(index, 0, PARALLEL_RECIPES - 1)] = Math.max(1, value);
    }

    public int getParallel(int index) {
        return parallels[Math.clamp(index, 0, PARALLEL_RECIPES - 1)];
    }

    public void setParallel(int index, int value) {
        parallels[Math.clamp(index, 0, PARALLEL_RECIPES - 1)] = Math.clamp(value, 1, MAX_PARALLEL);
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int value) {
        this.batchSize = Math.clamp(value, 1, MAX_BATCH_SIZE);
    }

    public int getParallelRecipes() {
        return PARALLEL_RECIPES;
    }

    @Nullable
    public OutputPreview getOutputPreview(int slot) {
        PumpOutput pending = pendingOutputs[slot];
        if (pending != null) return new OutputPreview(new FluidStack(pending.fluid(), 1), pending.amount(), true);
        PumpOutput running = runningOutputs[slot];
        return running == null ? null : new OutputPreview(new FluidStack(running.fluid(), 1), running.amount(), false);
    }

    @Override
    protected String getMachineTypeKey() {
        return "machine.spacemodulepump.machinetype";
    }

    @Override
    protected RecipeMap<?> getRecipeMapImpl() {
        // The pump uses the custom SpacePumpingRecipes map, not a GT RecipeMap.
        return null;
    }

    @Override
    protected @NotNull SpaceModulePumpInfinityGui getGui() {
        return new SpaceModulePumpInfinityGui(this);
    }

    @Override
    public IStructureDefinition<? extends tectech.thing.metaTileEntity.multi.base.TTMultiblockBase> getStructure_EM() {
        return buildModuleStructure(SpaceModulePumpInfinity::addOutputHatchToMachineList);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece("main", 0, 1, 0, errors)) return;
        checkElevatorLinkage(errors, "V");
        checkHasOutputHatch(errors);
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece("main", stackSize, hintsOnly, 0, 1, 0);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        return survivalBuildPiece("main", stackSize, 0, 1, 0, elementBudget, env, false, true);
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing_EM() {
        if (!mMachine || !isMountedOnFormedElevator()) return CheckRecipeResultRegistry.NO_RECIPE;
        if (pumpDuration > 0) return startPaidBatch();

        int duration = TICKS_PER_BATCH * batchSize;
        BigInteger balance = ownerUUID == null ? BigInteger.ZERO : getUserEU(ownerUUID);
        BigInteger totalCost = BigInteger.ZERO;
        PumpOutput[] planned = new PumpOutput[PARALLEL_RECIPES];
        CheckRecipeResult failure = CheckRecipeResultRegistry.NO_RECIPE;
        for (int index = 0; index < PARALLEL_RECIPES; index++) {
            if (pendingOutputs[index] != null) {
                if (failure == CheckRecipeResultRegistry.NO_RECIPE)
                    failure = CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
                continue;
            }
            FluidStack fluid = SpacePumpingRecipes.RECIPES.get(Pair.of(planetTypes[index], gasTypes[index]));
            if (fluid == null || fluid.amount <= 0) continue;

            int parallel = parallels[index];
            long eut = GTValues.V[14] + (parallel - 1L) * GTValues.V[13];
            BigInteger cost = BigInteger.valueOf(eut)
                .multiply(BigInteger.valueOf(duration));
            BigInteger nextCost = totalCost.add(cost);
            if (balance.compareTo(nextCost) < 0) {
                failure = CheckRecipeResultRegistry.insufficientStartupPower(cost);
                continue;
            }

            planned[index] = new PumpOutput(fluid.copy(), (long) fluid.amount * parallel * batchSize);
            totalCost = nextCost;
        }
        if (totalCost.signum() == 0) return failure;
        if (!addEUToGlobalEnergyMap(ownerUUID, totalCost.negate())) {
            return CheckRecipeResultRegistry.insufficientStartupPower(totalCost);
        }

        System.arraycopy(planned, 0, runningOutputs, 0, PARALLEL_RECIPES);
        pumpDuration = duration;
        costingEU = totalCost;
        costingEUText = totalCost.toString();
        return startPaidBatch();
    }

    private CheckRecipeResult startPaidBatch() {
        lEUt = 0;
        mEUt = 0;
        mEfficiencyIncrease = 10000;
        mMaxProgresstime = pumpDuration;
        markDirty();
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    protected boolean usesTickBatchedOutputs() {
        return false;
    }

    @Override
    public void outputAfterRecipe_EM() {
        for (int i = 0; i < PARALLEL_RECIPES; i++) {
            if (runningOutputs[i] == null) continue;
            pendingOutputs[i] = runningOutputs[i];
            runningOutputs[i] = null;
        }
        pumpDuration = 0;
        markDirty();
        flushPumpOutputs();
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        if (tile.isServerSide() && mMachine) {
            flushPumpOutputs();
            // Wireless deposits do not notify the controller.
            if (mMaxProgresstime <= 0 && (tick % TICKS_PER_BATCH == 0)) {
                scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
            }
        }
        super.onPostTick(tile, tick);
    }

    private void flushPumpOutputs() {
        List<IOutputHatch> hatches = null;
        for (int i = 0; i < PARALLEL_RECIPES; i++) {
            PumpOutput output = pendingOutputs[i];
            if (output == null) continue;
            if (hatches == null) {
                hatches = getOutputHatches().stream()
                    .sorted(Comparator.comparing(IOutputHatch::getHatchType))
                    .toList();
            }

            long remaining = output.amount();
            for (IOutputHatch hatch : hatches) {
                if (remaining <= 0) break;
                if (hatch instanceof MTEHatchOutputME me) {
                    // ME hatches accept long quantities directly.
                    var provider = me.getProvider();
                    long amount = provider.getCheckMode() ? Math.min(remaining, provider.getPhysicalSpace())
                        : remaining;
                    if (amount <= 0) continue;
                    IAEFluidStack stack = AEFluidStack.create(output.fluid())
                        .setStackSize(amount);
                    if (provider.storePartial(stack, false)) remaining -= amount;
                } else {
                    int amount = (int) Math.min(remaining, Integer.MAX_VALUE);
                    FluidStack chunk = new FluidStack(output.fluid(), amount);
                    addOutputPartial(chunk, List.of(hatch), true);
                    remaining -= amount - chunk.amount;
                }
            }

            if (remaining == output.amount()) continue;
            pendingOutputs[i] = remaining > 0 ? new PumpOutput(output.fluid(), remaining) : null;
            if (remaining == 0) scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
            markDirty();
        }
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal(getMachineTypeKey()))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.desc"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.flavour"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.selection.header"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.selection.slots"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.selection.rules"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.selection.batch"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.power.header"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.power.base"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.power.parallel"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.details"))
            .addInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.details.output"))
            .beginStructureBlock(1, 5, 2, false)
            .addController(StatCollector.translateToLocal("gt.mbtt.structure.front_center_4th_layer"))
            .addCasing("0-8", StatCollector.translateToLocal("gt.blockcasings.ig.0.name"), false)
            .addOutputHatch("1+", StatCollector.translateToLocal("gt.mbtt.structure.any_casing"), 1)
            .addStructureInfo(StatCollector.translateToLocal("machine.spacemodulepump.tooltip.structure.elevator"))
            .addStructureInfo("")
            .addStructureFooter(StatCollector.translateToLocal("ig.elevator.structure.SharedPower"))
            .toolTipFinisher();
        return tt;
    }

    private static IIconContainer engraving;

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        if (side == facing) {
            return new ITexture[] {
                Textures.BlockIcons.getCasingTextureForId(TileEntitySpaceElevator.CASING_INDEX_BASE),
                new TTRenderedExtendedFacingTexture(aActive ? ScreenON : ScreenOFF) };
        } else if (facing.getRotation(ForgeDirection.UP) == side || facing.getRotation(ForgeDirection.DOWN) == side) {
            return new ITexture[] {
                Textures.BlockIcons.getCasingTextureForId(TileEntitySpaceElevator.CASING_INDEX_BASE),
                new TTRenderedExtendedFacingTexture(engraving) };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(TileEntitySpaceElevator.CASING_INDEX_BASE) };
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister aBlockIconRegister) {
        engraving = Textures.BlockIcons.custom("gregtech", "iconsets/OVERLAY_SIDE_PUMP_MODULE");
        super.registerIcons(aBlockIconRegister);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setIntArray("planetTypes", planetTypes);
        aNBT.setIntArray("gasTypes", gasTypes);
        aNBT.setIntArray("parallels", parallels);
        aNBT.setInteger("batchSize", batchSize);
        aNBT.setInteger("pumpDuration", pumpDuration);
        aNBT.setString("pumpCost", costingEUText);
        writePumpOutputs(aNBT, "runningPumpOutputs", runningOutputs);
        writePumpOutputs(aNBT, "pendingPumpOutputs", pendingOutputs);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        int[] loadedPlanets = aNBT.getIntArray("planetTypes");
        int[] loadedGases = aNBT.getIntArray("gasTypes");
        int[] loadedParallels = aNBT.getIntArray("parallels");
        if (loadedPlanets.length == PARALLEL_RECIPES) {
            System.arraycopy(loadedPlanets, 0, planetTypes, 0, PARALLEL_RECIPES);
        }
        if (loadedGases.length == PARALLEL_RECIPES) {
            System.arraycopy(loadedGases, 0, gasTypes, 0, PARALLEL_RECIPES);
        }
        if (loadedParallels.length == PARALLEL_RECIPES) {
            for (int i = 0; i < PARALLEL_RECIPES; i++) {
                setParallel(i, loadedParallels[i]);
            }
        }
        if (aNBT.hasKey("batchSize")) {
            setBatchSize(aNBT.getInteger("batchSize"));
        }

        pumpDuration = aNBT.getInteger("pumpDuration");
        if (aNBT.hasKey("pumpCost")) {
            costingEUText = aNBT.getString("pumpCost");
            costingEU = new BigInteger(costingEUText);
        }
        readPumpOutputs(aNBT, "runningPumpOutputs", runningOutputs);
        readPumpOutputs(aNBT, "pendingPumpOutputs", pendingOutputs);
        if (!aNBT.hasKey("runningPumpOutputs") && mOutputFluids != null) {
            // Import the already charged outputs from an older tick-batched pump.
            for (int i = 0; i < Math.min(mOutputFluids.length, PARALLEL_RECIPES); i++) {
                FluidStack fluid = mOutputFluids[i];
                if (fluid == null || fluid.amount <= 0) continue;
                runningOutputs[i] = new PumpOutput(fluid, fluid.amount);
                pumpDuration = Math.max(1, mMaxProgresstime);
            }
            mOutputFluids = null;
        }
    }

    private static void writePumpOutputs(NBTTagCompound nbt, String key, PumpOutput[] outputs) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < outputs.length; i++) {
            PumpOutput output = outputs[i];
            if (output == null) continue;
            NBTTagCompound tag = output.fluid()
                .writeToNBT(new NBTTagCompound());
            tag.setInteger("slot", i);
            tag.setLong("amount", output.amount());
            list.appendTag(tag);
        }
        nbt.setTag(key, list);
    }

    private static void readPumpOutputs(NBTTagCompound nbt, String key, PumpOutput[] outputs) {
        NBTTagList list = nbt.getTagList(key, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            int slot = tag.getInteger("slot");
            long amount = tag.getLong("amount");
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(tag);
            if (slot >= 0 && slot < outputs.length && amount > 0 && fluid != null) {
                outputs[slot] = new PumpOutput(fluid, amount);
            }
        }
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new SpaceModulePumpInfinity(mName);
    }
}
