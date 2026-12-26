package com.MessTech.common.machine.mega;

import static com.MessTech.common.machine.mega.MegaShape.CIRCUIT;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE_GLOW;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_GLOW;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.machine.Base.MTProcessingLogic;
import com.cleanroommc.modularui.drawable.UITexture;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;

import bartworks.API.enums.CircuitImprint;
import bartworks.API.modularUI.BWUITextures;
import bartworks.API.recipe.BartWorksRecipeMaps;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;

public final class MTLargeCircuitAssemblyChamber extends MTMegaModeMachine<MTLargeCircuitAssemblyChamber> {

    private static final int LINE = 1;

    private final List<MTEHatchInputBus> rails = new ArrayList<>();
    final MegaImprints imprints = new MegaImprints();

    public MTLargeCircuitAssemblyChamber(int id, String name, String regionalName) {
        super(id, name, regionalName, CIRCUIT);
    }

    private MTLargeCircuitAssemblyChamber(String name) {
        super(name, CIRCUIT);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTLargeCircuitAssemblyChamber(mName);
    }

    private static final class Structure {

        static final IStructureDefinition<MTLargeCircuitAssemblyChamber> DEFINITION = MegaStructures.circuit();
    }

    @Override
    public IStructureDefinition<MTLargeCircuitAssemblyChamber> getStructureDefinition() {
        return Structure.DEFINITION;
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        rails.clear();
    }

    /** StructureLib visits the front track before the rear track, left to right on both, even when rotated. */
    boolean addRailInput(IGregTechTileEntity tile, int casing) {
        if (tile == null || !(tile.getMetaTileEntity() instanceof MTEHatchInputBus bus)) return false;
        if (!addInputBusToMachineList(tile, casing)) return false;
        if (mInputBusses.contains(bus)) rails.add(bus);
        return true;
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return machineMode == LINE ? BartWorksRecipeMaps.circuitAssemblyLineRecipes
            : RecipeMaps.circuitAssemblerRecipes;
    }

    @Nonnull
    @Override
    public Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        return Arrays.asList(RecipeMaps.circuitAssemblerRecipes, BartWorksRecipeMaps.circuitAssemblyLineRecipes);
    }

    @Override
    public int getMaxParallelRecipes() {
        return MegaCycle.CIRCUIT_PARALLEL;
    }

    @Override
    protected boolean canUseControllerSlotForRecipe() {
        // GT already includes an integrated circuit in assembler mode.
        return false;
    }

    private boolean learn(ItemStack stack) {
        CircuitImprint imprint = CircuitImprint.findCircuitImprintByImprintStack(stack);
        if (imprint == null || !imprints.record(imprint.id, stack)) return false;
        markDirty();
        scheduleRecipeCheckImmediate();
        return true;
    }

    private void readController() {
        ItemStack stack = getControllerSlot();
        if (stack != null && learn(stack) && stack.stackSize == 0) mInventory[getControllerSlotIndex()] = null;
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        super.onPostTick(tile, tick);
        if (tile.isServerSide() && mMachine && machineMode == LINE && tick % 10 == 0) readController();
    }

    @Override
    public void onLeftclick(IGregTechTileEntity tile, EntityPlayer player) {
        if (tile.isServerSide() && machineMode == LINE && player != null) {
            ItemStack held = player.getHeldItem();
            if (CircuitImprint.findCircuitImprintByImprintStack(held) != null) {
                boolean added = learn(held);
                if (added && held.stackSize == 0)
                    player.inventory.setInventorySlotContents(player.inventory.currentItem, null);
                if (added) player.inventory.markDirty();
                GTUtility.sendChatTrans(
                    player,
                    added ? "machine.megacircuit.learned" : "machine.megacircuit.duplicate",
                    imprints.size());
                return;
            }
        }
        super.onLeftclick(tile, player);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        imprints.save(tag);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        imprints.save(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        imprints.load(tag);
    }

    @Override
    public void addAdditionalTooltipInformation(ItemStack stack, List<String> tooltip) {
        super.addAdditionalTooltipInformation(stack, tooltip);
        MegaImprints stored = new MegaImprints();
        stored.load(stack.getTagCompound());
        if (stored.size() > 0) tooltip.add(translateToLocalFormatted("machine.megacircuit.count", stored.size()));
    }

    @Nonnull
    @Override
    public CheckRecipeResult checkProcessing() {
        if (machineMode == LINE) {
            readController();
            if (imprints.size() == 0) return SimpleCheckRecipeResult.ofFailure("no_imprint");
        }
        return super.checkProcessing();
    }

    private boolean hasImprint(GTRecipe recipe) {
        if (!(recipe.mSpecialItems instanceof ItemStack stack)) return false;
        // BartWorks checks the imprint item and its registered meta ID. Do not allocate an ItemStack per
        // recipe and per input pattern, or let a display tag change the identity of a learned imprint.
        CircuitImprint imprint = CircuitImprint.findCircuitImprintByImprintStack(stack);
        return imprint != null && imprints.contains(imprint.id);
    }

    @Override
    protected ProcessingLogic createProcessingLogic() {
        return new MTProcessingLogic() {

            private MegaRailInputs track;

            @Override
            public @Nonnull ProcessingLogic setInputItems(List<ItemStack> inputs) {
                track = inputs instanceof MegaRailInputs rail ? rail : null;
                return super.setInputItems(inputs);
            }

            @Override
            public @Nonnull ProcessingLogic setInputItems(ItemStack... inputs) {
                track = null;
                return super.setInputItems(inputs);
            }

            @Override
            public boolean tryCachePossibleRecipesFromPattern(IDualInputInventoryWithPattern inv) {
                // A failed pattern may start working after recording an additional imprint.
                return machineMode == LINE || super.tryCachePossibleRecipesFromPattern(inv);
            }

            @Override
            protected @Nonnull Stream<GTRecipe> findRecipeMatches(RecipeMap<?> map) {
                if (machineMode != LINE) return super.findRecipeMatches(map);
                if (inputItems.length == 0 || inputFluids.length == 0) return Stream.empty();
                // The normal query has just one special slot. Apply RecipeMapBackend's filters once to the
                // (small) live CAL pool with the learned set in place of that single slot, including on ME jobs.
                return BartWorksRecipeMaps.circuitAssemblyLineRecipes.getAllRecipes()
                    .stream()
                    .filter(recipe -> recipe.mEnabled && !recipe.mFakeRecipe && hasImprint(recipe))
                    .filter(recipe -> recipe.isRecipeInputEqual(false, inputFluids, inputItems));
            }

            @Override
            @Nonnull
            protected CheckRecipeResult validateRecipe(@Nonnull GTRecipe recipe) {
                if (recipe.mEUt > getMaxInputVoltage()) {
                    return CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt);
                }
                if (machineMode != LINE) return CheckRecipeResultRegistry.SUCCESSFUL;
                if (!hasImprint(recipe)) return CheckRecipeResultRegistry.NO_RECIPE;
                if (track != null && !track.matches(recipe.mInputs))
                    return SimpleCheckRecipeResult.ofFailure("mt_mega_order");
                return CheckRecipeResultRegistry.SUCCESSFUL;
            }
        }.enablePerfectOverclock()
            .setMaxParallelSupplier(this::getLimitedMaxParallel);
    }

    @Override
    public ArrayList<ItemStack> getStoredInputsForColor(Optional<Byte> color) {
        if (machineMode != LINE) return super.getStoredInputsForColor(color);
        MegaRailInputs inputs = new MegaRailInputs();
        for (MTEHatchInputBus bus : rails) {
            if (!bus.isValid()) continue;
            if (color.isPresent() && bus.getColor() != -1 && bus.getColor() != color.get()) continue;
            bus.mRecipeMap = getRecipeMap();
            ItemStack stack = bus instanceof MTEHatchInputBusME me ? me.getFirstValidStack(true) : bus.getFirstStack();
            if (stack == null || stack.stackSize <= 0) break;
            inputs.accept(stack, bus instanceof MTEHatchInputBusME);
        }
        return inputs;
    }

    @Override
    public String getMachineModeName(int mode) {
        return translateToLocal("machine.megacircuit.mode." + mode);
    }

    @Override
    public void setMachineModeIcons() {
        machineModeIcons.clear();
        machineModeIcons.add(BWUITextures.OVERLAY_BUTTON_ASSEMBLER_MODE);
        machineModeIcons.add(BWUITextures.OVERLAY_BUTTON_LINE_MODE);
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MegaCircuitGui(this).withMachineModeIcons(modeIcons());
    }

    @Override
    protected UITexture[] modeIcons() {
        return new UITexture[] { GTGuiTextures.OVERLAY_BUTTON_ASSEMBLER_MODE,
            GTGuiTextures.OVERLAY_BUTTON_PRECISE_MODE };
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GTCEU_LOOP_ASSEMBLER;
    }

    @Override
    public ITexture getCasingTexture() {
        return Casings.SolidSteelMachineCasing.getCasingTexture();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
        boolean active, boolean redstone) {
        return Textures.BlockIcons.createTextureWithCasing(
            this,
            side,
            facing,
            active,
            OVERLAY_FRONT_ASSEMBLY_LINE,
            OVERLAY_FRONT_ASSEMBLY_LINE_GLOW,
            OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE,
            OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE_GLOW);
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(translateToLocal("machine.megacircuit.machinetype"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.desc"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.header"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.modes"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.imprint"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.memory"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.all"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.order"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.process.pattern"))
            .addSeparator()
            .addInfo(translateToLocal("machine.megacircuit.tooltip.power.header"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.power.parallel"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.power.overclock"))
            .addSeparator()
            .addInfo(translateToLocal("machine.megacircuit.tooltip.details"))
            .addInfo(translateToLocal("machine.megacircuit.tooltip.details.hint"))
            .beginStructureBlock(CIRCUIT.width, CIRCUIT.height, CIRCUIT.depth, false)
            .addController(translateToLocal("machine.mega.structure.controller"))
            .addEnergyHatch("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addInputBus("1+", translateToLocal("machine.mega.structure.rails"), 1, 2)
            .addOutputBus("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addInputHatch("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addStructureInfo(translateToLocal("machine.megacircuit.tooltip.structure"))
            .toolTipFinisher();
        return tt;
    }
}
