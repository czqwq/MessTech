package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofChain;
import static gregtech.api.enums.GTValues.STEAM_PER_WATER;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTUtility.validMTEList;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures.BlockIcons;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.recipe.maps.LargeBoilerFuelBackend;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSolidifier;

/** A common dual-stack boiler. All five material tiers boil water into ordinary steam. */
@IMetaTileEntity.SkipGenerateDescription
public final class MTSteamBoiler extends MTSteamMultiBlockBase<MTSteamBoiler> implements ISurvivalConstructable {

    private static final String MAIN = "main";
    private static final Map<MTSteamBoilerTier, IStructureDefinition<MTSteamBoiler>> STRUCTURES = new EnumMap<>(
        MTSteamBoilerTier.class);
    private final MTSteamBoilerTier type;
    private int throttle;
    private boolean wireless;
    // These credits are independent of the current throttle, overclock and output destination.
    private long fuelReserve;
    private int excessFuel;
    private int waterCredit;
    private int currentSteam;
    private int currentWater;
    private long detectedWater;
    private Burn pending;

    public MTSteamBoiler(int id, String name, String regionalName, int tier) {
        super(id, name, regionalName);
        this.type = MTSteamBoilerTier.values()[tier];
    }

    private MTSteamBoiler(String name, MTSteamBoilerTier type) {
        super(name);
        this.type = type;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTSteamBoiler(mName, type);
    }

    @Override
    public String getMachineType() {
        return translateToLocal("gt.mbtt.machine_type.boiler");
    }

    @Override
    public int getTierRecipes() {
        return 1;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.largeBoilerFakeFuels;
    }

    @Override
    protected boolean filtersFluid() {
        return false;
    }

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return false;
    }

    @Override
    protected boolean isHighPressure() {
        return type != MTSteamBoilerTier.BRONZE;
    }

    @Override
    protected Casings getCurrentCasing() {
        return type.casing;
    }

    @Override
    protected IIconContainer getActiveOverlay() {
        return BlockIcons.OVERLAY_FRONT_LARGE_BOILER_ACTIVE;
    }

    @Override
    protected IIconContainer getInactiveOverlay() {
        return BlockIcons.OVERLAY_FRONT_LARGE_BOILER;
    }

    @Override
    protected IIconContainer getActiveGlowOverlay() {
        return BlockIcons.OVERLAY_FRONT_LARGE_BOILER_ACTIVE_GLOW;
    }

    @Override
    protected IIconContainer getInactiveGlowOverlay() {
        return BlockIcons.OVERLAY_FRONT_LARGE_BOILER_GLOW;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MTSteamBoilerGui(this);
    }

    @Override
    public boolean supportsPowerPanel() {
        return false;
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GTCEU_LOOP_BOILER;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        String casing = translateToLocal("gt.mbtt.structure.any_normal_casing");
        MultiblockTooltipBuilder builder = new MultiblockTooltipBuilder().addMachineType(getMachineType())
            .addInfo(translateToLocalFormatted("messtech.steam.boiler.rate", formatNumber(type.steamPerTick(0, 0))))
            .addInfo(translateToLocal("messtech.steam.boiler.fuel"))
            .addInfo(translateToLocalFormatted("messtech.steam.boiler.minFuel", formatNumber(type.originalEUt)));
        if (type.highTier) builder.addInfo(translateToLocal("messtech.steam.boiler.whitelist"));
        return builder.addInfo(translateToLocalFormatted("messtech.steam.boiler.water", STEAM_PER_WATER))
            .addInfo(translateToLocalFormatted("messtech.steam.boiler.throttle", type.highTier ? 450 : 150))
            .addInfo(translateToLocal("messtech.steam.boiler.overclock"))
            .addInfo(translateToLocal("messtech.steam.boiler.output"))
            .beginStructureBlock(7, 8, 5, false)
            .addController(translateToLocal("gt.mbtt.structure.front_center_2nd_layer"))
            .addCasing("109", type.casing.getLocalizedName(), false)
            .addCasing("35", type.firebox.getLocalizedName(), false)
            .addCasing("41", type.pipe.getLocalizedName(), false)
            .addInputBus("0+", casing, 1)
            .addInputHatch("1+", casing, 1)
            .addMiscHatch("0+", translateToLocal("messtech.machine.steam.hatch.output.name"), casing, 1)
            .addMiscHatch("0+", translateToLocal("messtech.machine.steam.hatch.upload.name"), casing, 1)
            .toolTipFinisher();
    }

    @Override
    public IStructureDefinition<MTSteamBoiler> getStructureDefinition() {
        return STRUCTURES.computeIfAbsent(type, MTSteamBoiler::createStructure);
    }

    private static IStructureDefinition<MTSteamBoiler> createStructure(MTSteamBoilerTier tier) {
        return StructureDefinition.<MTSteamBoiler>builder()
            .addShape(MAIN, MTSteamBoilerTier.SHAPE)
            .addElement(
                'C',
                ofChain(
                    buildHatchAdder(MTSteamBoiler.class).adder(MTSteamBoiler::addSteamOutput)
                        .hatchIds(MTSteamRegistration.OUTPUT_ID, MTSteamRegistration.UPLOAD_ID)
                        .shouldReject(boiler -> boiler.wireless || !boiler.mOutputHatches.isEmpty())
                        .casingIndex(tier.casing.getTextureId())
                        .hint(1)
                        .build(),
                    buildHatchAdder(MTSteamBoiler.class).atLeast(SteamHatchElement.InputBus_Steam, InputBus, InputHatch)
                        .casingIndex(tier.casing.getTextureId())
                        .hint(1)
                        .buildAndChain(),
                    ofBlock(tier.casing.getBlock(), tier.casing.getBlockMeta())))
            .addElement('H', ofBlock(tier.firebox.getBlock(), tier.firebox.getBlockMeta()))
            .addElement('P', ofBlock(tier.pipe.getBlock(), tier.pipe.getBlockMeta()))
            .build();
    }

    private boolean addSteamOutput(IGregTechTileEntity tile, int casingIndex) {
        return tile != null
            && (tile.getMetaTileEntity() instanceof MTSteamOutputHatch
                || tile.getMetaTileEntity() instanceof MTSteamWirelessUploadHatch)
            && addOutputHatchToMachineList(tile, casingIndex);
    }

    @Override
    public boolean addInputHatchToMachineList(IGregTechTileEntity tile, int casingIndex) {
        // Neither crafting buffers nor mold hatches provide a free fluid input for this boiler.
        if (tile == null || tile.getMetaTileEntity() instanceof MTSteamWirelessDownloadHatch
            || tile.getMetaTileEntity() instanceof IDualInputHatch
            || tile.getMetaTileEntity() instanceof MTEHatchSolidifier) return false;
        return super.addInputHatchToMachineList(tile, casingIndex);
    }

    @Override
    public void construct(ItemStack trigger, boolean hintsOnly) {
        buildPiece(MAIN, trigger, hintsOnly, 3, 6, 0);
    }

    @Override
    public int survivalConstruct(ItemStack trigger, int budget, ISurvivalBuildEnvironment environment) {
        if (mMachine) return -1;
        return survivalBuildPiece(MAIN, trigger, 3, 6, 0, budget, environment, false, true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece(MAIN, 3, 6, 0, errors)) return;
        checkHasInputHatch(errors);
        updateHatchTexture();
        mInputHatches.forEach(hatch -> hatch.mRecipeMap = null);
        clearFuelFilters();
    }

    private void clearFuelFilters() {
        // Water and furnace fuels need not appear in NEI's boiler fuel map.
        mInputBusses.forEach(bus -> bus.mRecipeMap = null);
        mSteamInputs.forEach(bus -> bus.mRecipeMap = null);
    }

    public int getThrottle() {
        return throttle;
    }

    public void setThrottle(int value) {
        int clamped = Math.max(0, Math.min(25, value));
        if (throttle == clamped) return;
        throttle = clamped;
        settingsChanged();
    }

    public boolean isThrottleOverridden() {
        ItemStack circuit = mInventory[1];
        return ItemList.Circuit_Integrated.isStackEqual(circuit, true, true) && circuit.getItemDamage() >= 1
            && circuit.getItemDamage() <= 25;
    }

    public int getEffectiveThrottle() {
        return isThrottleOverridden() ? mInventory[1].getItemDamage() : throttle;
    }

    public boolean isWirelessOutput() {
        return wireless;
    }

    public void setWirelessOutput(boolean enabled) {
        if (wireless == enabled) return;
        wireless = enabled;
        settingsChanged();
    }

    private void settingsChanged() {
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isServerSide()) {
            getBaseMetaTileEntity().markDirty();
            scheduleRecipeCheckImmediate();
        }
    }

    public int getTargetSteamPerTick() {
        return type.steamPerTick(getEffectiveThrottle(), getSteamOverclock());
    }

    public int getCurrentSteamPerTick() {
        return currentSteam;
    }

    public int getCurrentWaterPerTick() {
        return currentWater;
    }

    public long getDetectedWater() {
        return detectedWater;
    }

    public long getFuelReserve() {
        return fuelReserve / MTSteamBoilerMath.fuelCost(1, getSteamOverclock());
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setByte("mtBoilerThrottle", (byte) throttle);
        tag.setBoolean("mtBoilerWireless", wireless);
        tag.setLong("mtBoilerFuel", fuelReserve);
        tag.setInteger("mtBoilerWater", waterCredit);
        tag.setByte("mtBoilerRemainder", (byte) excessFuel);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        throttle = Math.max(0, Math.min(25, tag.getInteger("mtBoilerThrottle")));
        wireless = tag.getBoolean("mtBoilerWireless");
        fuelReserve = Math.max(0, tag.getLong("mtBoilerFuel"));
        waterCredit = Math.max(0, tag.getInteger("mtBoilerWater"));
        excessFuel = Math.max(0, Math.min(79, tag.getInteger("mtBoilerRemainder")));
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        currentSteam = currentWater = 0;
        super.onPostTick(tile, tick);
    }

    // GT creates temporary snapshots for ME inputs, then commits them in endRecipeProcessing().
    // Keep both the fuel purchase and delivery pending until the commit has succeeded.
    private static final class Burn {

        // GT reads decremented ME snapshots during endRecipeProcessing. Keep the original quantities until
        // that succeeds, before updateSlots can remove empty physical stacks or sort them into other slots.
        final List<Runnable> undo = new ArrayList<>();
        int litres;
        int water;
        int overclock;
        long fuel;
        int remainder;

        void take(FluidStack fluid, int amount) {
            int before = fluid.amount;
            undo.add(() -> fluid.amount = before);
            fluid.amount -= amount;
        }

        void take(ItemStack item, int amount) {
            int before = item.stackSize;
            undo.add(() -> item.stackSize = before);
            item.stackSize -= amount;
        }

        void restoreInputs() {
            for (int i = undo.size() - 1; i >= 0; i--) undo.get(i)
                .run();
        }
    }

    @Override
    public @NotNull CheckRecipeResult checkProcessing() {
        pending = null;
        // Inspect the same live stacks (or ME snapshots) that will be debited, even when ignition fails.
        List<FluidStack> fluids = getStoredFluids();
        detectedWater = 0;
        for (FluidStack fluid : fluids) {
            if (fluid.amount > 0 && isFeedWater(fluid)) detectedWater += fluid.amount;
        }
        if (wireless && getBaseMetaTileEntity().getOwnerUuid() == null) {
            return SimpleCheckRecipeResult.ofFailure("messtech_boiler_network");
        }
        if (!wireless && mOutputHatches.isEmpty()) {
            return SimpleCheckRecipeResult.ofFailure("messtech_boiler_output");
        }
        int capacity = routeSteam(getTargetSteamPerTick(), true);
        if (capacity <= 0) return CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;

        int target = MTSteamBoilerMath.waterLimitedSteam(capacity, detectedWater, waterCredit);
        if (target == 0) return SimpleCheckRecipeResult.ofFailure("messtech_boiler_water");

        Burn burn = new Burn();
        burn.overclock = getSteamOverclock();
        burn.fuel = fuelReserve;
        burn.remainder = excessFuel;
        long wanted = MTSteamBoilerMath.fuelCost(target, burn.overclock);
        if (burn.fuel < wanted) refuel(burn, fluids, wanted);
        burn.litres = (int) Math.min(target, burn.fuel / MTSteamBoilerMath.fuelCost(1, burn.overclock));
        if (burn.litres == 0) {
            return SimpleCheckRecipeResult
                .ofFailure(type.highTier ? "messtech_boiler_high_fuel" : "messtech_boiler_fuel");
        }
        burn.water = MTSteamBoilerMath.waterNeeded(burn.litres, waterCredit);
        int remaining = burn.water;
        for (FluidStack fluid : fluids) {
            if (remaining == 0) break;
            if (fluid.amount <= 0 || !isFeedWater(fluid)) continue;
            int used = Math.min(remaining, fluid.amount);
            burn.take(fluid, used);
            remaining -= used;
        }
        if (remaining > 0) {
            burn.restoreInputs();
            return SimpleCheckRecipeResult.ofFailure("messtech_boiler_water");
        }
        pending = burn;
        lEUt = 0;
        mEfficiency = 10000;
        mMaxProgresstime = 1;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private static boolean isFeedWater(FluidStack stack) {
        return stack.getFluid() != null && MTSteamBoilerMath.isFeedWater(
            stack.getFluid()
                .getName());
    }

    private void refuel(Burn burn, List<FluidStack> fluids, long wanted) {
        for (FluidStack fluid : fluids) {
            if (fluid.amount < 1000 || isFeedWater(fluid)) continue;
            if (type.highTier && !LargeBoilerFuelBackend.isAllowedFuel(fluid)) continue;
            GTRecipe recipe = RecipeMaps.largeBoilerFakeFuels.findRecipeQuery()
                .fluids(fluid)
                .find();
            if (recipe == null) continue;
            long budget = type.steamBudget(recipe.mDuration);
            int buckets = (int) Math.min(fluid.amount / 1000, (wanted - burn.fuel + budget - 1) / budget);
            burn.take(fluid, buckets * 1000);
            burn.fuel += buckets * budget;
            if (burn.fuel >= wanted) return;
        }

        List<ItemStack> inputs = getStoredInputs();
        clearFuelFilters();
        for (ItemStack input : inputs) {
            if (input.stackSize <= 0 || GTUtility.getFluidForFilledItem(input, true) != null) continue;
            if (type.highTier && !LargeBoilerFuelBackend.isAllowedFuel(input)) continue;
            long value = GTModHandler.getFuelValue(input);
            if (value < type.originalEUt) continue;
            int consumed = 0;
            while (burn.fuel < wanted && consumed < input.stackSize) {
                int ticks = (int) ((value + burn.remainder) / 80);
                burn.remainder = (int) ((value + burn.remainder) % 80);
                burn.fuel += type.steamBudget(LargeBoilerFuelBackend.getBurntimeRatioTicks(ticks, 20));
                consumed++;
            }
            burn.take(input, consumed);
            if (burn.fuel >= wanted) return;
        }
    }

    @Override
    public void endRecipeProcessing() {
        Burn burn = pending;
        pending = null;
        super.endRecipeProcessing();
        if (burn == null) return;
        if (!checkRecipeResult.wasSuccessful()) {
            burn.restoreInputs();
            mMaxProgresstime = 0;
            return;
        }

        // Live stacks can belong to a different chunk from the controller. Persist those inventories too.
        if (burn.fuel != fuelReserve) {
            updateSlots();
            for (var bus : validMTEList(mSteamInputs)) bus.getBaseMetaTileEntity()
                .markDirty();
            for (var bus : validMTEList(mInputBusses)) bus.getBaseMetaTileEntity()
                .markDirty();
        }
        if (burn.water > 0 || burn.fuel != fuelReserve) {
            for (var hatch : validMTEList(mInputHatches)) hatch.getBaseMetaTileEntity()
                .markDirty();
        }

        currentSteam = routeSteam(burn.litres, false);
        currentWater = burn.water;
        // Keep any unshipped steam as prepaid water and unspent fuel, even if the destination vanished.
        fuelReserve = burn.fuel - MTSteamBoilerMath.fuelCost(currentSteam, burn.overclock);
        excessFuel = burn.remainder;
        waterCredit = MTSteamBoilerMath.waterCreditAfter(burn.litres, waterCredit) + (burn.litres - currentSteam);
        getBaseMetaTileEntity().markDirty();
        if (currentSteam == 0) {
            mMaxProgresstime = 0;
            checkRecipeResult = wireless ? SimpleCheckRecipeResult.ofFailure("messtech_boiler_network")
                : CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
        }
    }

    private int routeSteam(int amount, boolean simulate) {
        if (wireless) {
            return simulate || MTSteamNetworkRuntime.addSteam(getBaseMetaTileEntity().getOwnerUuid(), amount) ? amount
                : 0;
        }
        int remaining = amount;
        for (MTEHatchOutput hatch : validMTEList(mOutputHatches)) {
            remaining -= hatch.fill(Materials.Steam.getGas(remaining), !simulate);
            if (remaining == 0) break;
        }
        return amount - remaining;
    }
}
