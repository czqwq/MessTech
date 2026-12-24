package com.MessTech.common.machine.AIC;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;

import java.util.List;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.machine.Base.MTProcessingLogic;
import com.MessTech.common.machine.Base.MTWirelessMultiMachineBase;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.util.Vec3Impl;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Mods;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.enums.TierEU;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import tectech.thing.casing.TTCasingsContainer;

/**
 * AIC 模块机器基类：移植神锻 {@code MTEBaseModule} 的模块连接与结构，但数值改为
 * <ul>
 * <li>并行 = {@link Integer#MAX_VALUE}（INT 上限）</li>
 * <li>无线电网供电（无能源仓）</li>
 * <li>默认加工耗时 1 秒（20 tick）；等离子/奇异模块覆盖性能参数</li>
 * </ul>
 * 模块结构直接使用神锻模块的 7×7×13 shape（A = Phonon Conduit，B = I/O 仓，C..G = 神锻机壳）。
 * 具体的等离子/奇异模块注册时继承本类。
 */
public abstract class MTEAICModuleBase extends MTWirelessMultiMachineBase<MTEAICModuleBase>
    implements ISurvivalConstructable {

    /** 神锻模块结构（13 层 × 7×7，控制器在前端中心）。 */
    protected static final String[][] MODULE_SHAPE = {
        { "       ", "  BBB  ", " BBBBB ", " BB~BB ", " BBBBB ", "  BBB  ", "       " },
        { "  CCC  ", " CFFFC ", "CFFFFFC", "CFFFFFC", "CFFFFFC", " CFFFC ", "  CCC  " },
        { "       ", "       ", "   E   ", "  EAE  ", "   E   ", "       ", "       " },
        { "       ", "       ", "   E   ", "  EAE  ", "   E   ", "       ", "       " },
        { "       ", "       ", "   E   ", "  EAE  ", "   E   ", "       ", "       " },
        { "       ", "       ", "   E   ", "  EAE  ", "   E   ", "       ", "       " },
        { "       ", "       ", "   E   ", "  EAE  ", "   E   ", "       ", "       " },
        { "       ", "       ", "       ", "   D   ", "       ", "       ", "       " },
        { "       ", "       ", "       ", "   D   ", "       ", "       ", "       " },
        { "       ", "       ", "       ", "   D   ", "       ", "       ", "       " },
        { "       ", "       ", "       ", "   D   ", "       ", "       ", "       " },
        { "       ", "       ", "       ", "   D   ", "       ", "       ", "       " },
        { "       ", "       ", "       ", "   G   ", "       ", "       ", "       " } };

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final int HORIZONTAL_OFFSET = 3;
    private static final int VERTICAL_OFFSET = 3;
    private static final int DEPTH_OFFSET = 0;
    private static final Vec3Impl FIRST_CORNER = new Vec3Impl(-HORIZONTAL_OFFSET, -VERTICAL_OFFSET, -DEPTH_OFFSET);
    private static final Vec3Impl LAST_CORNER = new Vec3Impl(
        MODULE_SHAPE[0][0].length() - 1 - HORIZONTAL_OFFSET,
        MODULE_SHAPE[0].length - 1 - VERTICAL_OFFSET,
        MODULE_SHAPE.length - 1 - DEPTH_OFFSET);

    /** 神锻模块的机壳贴图页（与 MTEBaseModule.TEXTURE_INDEX 相同），模块 I/O 仓也按它染色。 */
    private static final int TEXTURE_INDEX = 960;
    private static IIconContainer ScreenON;
    private static IIconContainer ScreenOFF;

    protected static final IStructureDefinition<MTEAICModuleBase> MODULE_STRUCTURE = StructureDefinition
        .<MTEAICModuleBase>builder()
        .addShape(STRUCTURE_PIECE_MAIN, MODULE_SHAPE)
        .addElement('A', ofBlock(TTCasingsContainer.GodforgeCasings, 8))
        .addElement(
            'B',
            HatchElementBuilder.<MTEAICModuleBase>builder()
                .atLeast(
                    HatchElement.InputBus,
                    HatchElement.OutputBus,
                    HatchElement.InputHatch,
                    HatchElement.OutputHatch)
                .casingIndex(TEXTURE_INDEX)
                .hint(1)
                .buildAndChain(ofBlock(TTCasingsContainer.GodforgeCasings, 0)))
        .addElement('C', ofBlock(TTCasingsContainer.GodforgeCasings, 0))
        .addElement('D', ofBlock(TTCasingsContainer.GodforgeCasings, 1))
        .addElement('E', ofBlock(TTCasingsContainer.GodforgeCasings, 2))
        .addElement('F', ofBlock(TTCasingsContainer.GodforgeCasings, 3))
        .addElement('G', ofBlock(TTCasingsContainer.GodforgeCasings, 4))
        .build();

    // Only the active controller may grant a connection. The GUI setter is client-only.
    private boolean isConnected;
    private boolean waitingForModuleChunks;

    public MTEAICModuleBase(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTEAICModuleBase(String aName) {
        super(aName);
    }

    /** 模块所属分组；具体模块返回自己的 {@link AICModuleGroup}。 */
    public abstract AICModuleGroup getModuleGroup();

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return switch (getModuleGroup()) {
            case SMELTING -> SoundResource.GT_MACHINES_EBF_LOOP;
            case MOLTEN -> SoundResource.GT_MACHINES_ARC_FURNACE_LOOP;
            case PLASMA -> SoundResource.GT_MACHINES_PLASMAFORGE_LOOP;
            case EXOTIC, EXOTIC_MAGMATTER -> SoundResource.GT_MACHINES_EYE_OF_HARMONY_LOOP;
            case ASSEMBLY -> SoundResource.GTCEU_LOOP_ASSEMBLER;
            case FORMING -> SoundResource.GTCEU_LOOP_FORGE_HAMMER;
            case CHEMICAL -> SoundResource.GTCEU_LOOP_CHEMICAL;
            case SEPARATION -> SoundResource.GT_MACHINES_DISTILLERY_LOOP;
            case PARTICLE -> SoundResource.GT_MACHINES_FUSION_LOOP;
        };
    }

    protected int getCycleDuration() {
        return 20;
    }

    protected int getWirelessEnergyDivisor() {
        return 1;
    }

    protected boolean hasExpandedParallelPower() {
        return false;
    }

    /** A private recipe copy may change yields without modifying a shared GT recipe map. */
    protected GTRecipe getProcessingRecipe(GTRecipe recipe) {
        return recipe;
    }

    public void connect() {
        if (isConnected) return;
        isConnected = true;
        scheduleRecipeCheckImmediate();
    }

    public void disconnect() {
        isConnected = false;
    }

    public boolean isConnected() {
        return isConnected && !waitingForModuleChunks;
    }

    public void setConnected(boolean connected) {
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isClientSide()) isConnected = connected;
    }

    @Override
    public void onUnload() {
        disconnect();
        super.onUnload();
    }

    @Override
    public IStructureDefinition<MTEAICModuleBase> getStructureDefinition() {
        return MODULE_STRUCTURE;
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, net.minecraft.item.ItemStack aStack,
        List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET, errors)) return;
        checkHasAnyInput(errors);
        checkHasAnyOutput(errors);
    }

    @Override
    public void construct(net.minecraft.item.ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET);
    }

    @Override
    public int survivalConstruct(net.minecraft.item.ItemStack stackSize, int elementBudget,
        ISurvivalBuildEnvironment env) {
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFFSET,
            VERTICAL_OFFSET,
            DEPTH_OFFSET,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        // 模块没有能源仓，全部走无线电网。
        setEnableWirelessFunc(true);
        setEnableWireless(true);
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (aBaseMetaTileEntity.isServerSide()) {
            // The module extends beyond the main hull. Do not let GT treat a partially loaded structure as broken.
            if (waitingForModuleChunks || mStartUpCheck == 1 || mUpdate == 1 || aTick % 20 == 0) {
                if (!moduleChunksLoaded(aBaseMetaTileEntity)) {
                    waitingForModuleChunks = true;
                    mMachine = false;
                    aBaseMetaTileEntity.setActive(false);
                    return;
                }
                if (waitingForModuleChunks) {
                    waitingForModuleChunks = false;
                    checkStructure(true, aBaseMetaTileEntity);
                }
            }
            // Structure checks must run even before the controller chunk is loaded.
            super.onPostTick(aBaseMetaTileEntity, aTick);
            if (!isConnected()) aBaseMetaTileEntity.setActive(false);
        }
    }

    private boolean moduleChunksLoaded(IGregTechTileEntity base) {
        Vec3Impl first = getExtendedFacing().getWorldOffset(FIRST_CORNER);
        Vec3Impl last = getExtendedFacing().getWorldOffset(LAST_CORNER);
        return base.getWorld()
            .checkChunksExist(
                base.getXCoord() + Math.min(first.get0(), last.get0()),
                0,
                base.getZCoord() + Math.min(first.get2(), last.get2()),
                base.getXCoord() + Math.max(first.get0(), last.get0()),
                255,
                base.getZCoord() + Math.max(first.get2(), last.get2()));
    }

    @Override
    protected void runMachine(IGregTechTileEntity base, long tick) {
        // GT may already have a saved output waiting for its final tick.
        if (isConnected()) super.runMachine(base, tick);
    }

    /**
     * 所有 AIC 模块共用的处理逻辑：模块自定周期、无线扣电、INT 并行、无超频。
     */
    @Override
    public CheckRecipeResult checkProcessing() {
        if (!isConnected()) return CheckRecipeResultRegistry.NO_RECIPE;
        return super.checkProcessing();
    }

    @Override
    protected ProcessingLogic createProcessingLogic() {
        return new MTProcessingLogic() {

            @Override
            public CheckRecipeResult process() {
                setEuModifier(1.0F);
                setSpeedBonus(getSpeedBonus());
                setOverclock(2, 4);
                return super.process();
            }

            @Override
            protected CheckRecipeResult validateRecipe(GTRecipe recipe) {
                // Expanded amperage pays for parallel operations only. The no-OC calculator uses recipe EU/t.
                if (hasExpandedParallelPower() && recipe.mEUt > getProcessingVoltage()) {
                    return CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt);
                }
                return super.validateRecipe(recipe);
            }

            @Override
            protected ParallelHelper createParallelHelper(GTRecipe recipe) {
                final GTRecipe effectiveRecipe = getProcessingRecipe(recipe);
                // A fixed one-tick module must not inherit the global one-long-batch calculator's duration cap.
                final ParallelHelper helper = hasExpandedParallelPower()
                    ? new ParallelHelper().setRecipe(effectiveRecipe)
                        .setItemInputs(inputItems)
                        .setFluidInputs(inputFluids)
                        .setAvailableEUt(availableVoltage * availableAmperage)
                        .setMachine(machine, protectItems, protectFluids)
                        .setRecipeLocked(recipeLockableMachine, isRecipeLocked)
                        .setMaxParallel(maxParallel)
                        .setEUtModifier(euModifier)
                        .enableBatchMode(batchSize)
                        .setConsumption(true)
                        .setOutputCalculation(true)
                    : super.createParallelHelper(effectiveRecipe);
                if (isEnableWireless()) helper.setConsumption(false);
                return helper;
            }

            @Override
            protected OverclockCalculator createOverclockCalculator(GTRecipe recipe) {
                return OverclockCalculator.ofNoOverclock(recipe);
            }

            @Override
            protected double calculateDuration(GTRecipe recipe, ParallelHelper helper, OverclockCalculator calculator) {
                return getCycleDuration();
            }

            @Override
            protected CheckRecipeResult onRecipeStart(GTRecipe recipe) {
                if (isEnableWireless()) {
                    final CheckRecipeResult result = startWirelessRecipe(
                        recipe,
                        calculatedParallels,
                        Math.max(1L, getProcessingVoltage() / getWirelessEnergyDivisor()),
                        duration,
                        inputFluids,
                        inputItems);
                    if (!result.wasSuccessful()) return result;
                    overwriteCalculatedEut(0);
                }
                return CheckRecipeResultRegistry.SUCCESSFUL;
            }
        }.setMaxParallelSupplier(() -> Integer.MAX_VALUE);
    }

    @Override
    protected void setProcessingLogicPower(ProcessingLogic logic) {
        super.setProcessingLogicPower(logic);
        if (isEnableWireless()) {
            setupWirelessProcessingPowerLogic(logic);
        }
    }

    @Override
    public int getMaxParallelRecipes() {
        return Integer.MAX_VALUE;
    }

    /** 功率面板填入的处理电压（EU/t），无线扣电按它算；对应神锻模块的 processingVoltage。 */
    private static final long LEGACY_VOLTAGE = 2_000_000_000L;
    private long processingVoltage;

    public long getProcessingVoltage() {
        if (processingVoltage > 0) return processingVoltage;
        return hasExpandedParallelPower() ? TierEU.RECIPE_MAX : LEGACY_VOLTAGE;
    }

    public void setProcessingVoltage(long value) {
        this.processingVoltage = Math.max(1L, value);
        markDirty();
    }

    @Override
    protected void setupWirelessProcessingPowerLogic(ProcessingLogic logic) {
        logic.setAvailableVoltage(getProcessingVoltage());
        logic.setAvailableAmperage(
            hasExpandedParallelPower()
                ? Math.max(1L, Math.min(Integer.MAX_VALUE, Long.MAX_VALUE / getProcessingVoltage()))
                : 1);
        logic.setAmperageOC(false);
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return false;
    }

    @Override
    protected float getSpeedBonus() {
        return 1.0F;
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MTAICModuleGui<>(this);
    }

    /** 与神锻 {@code MTEBaseModule#getTexture} 相同：神锻模块机壳 + 正面屏幕贴图（运行/停机两种）。 */
    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        if (side == facing) {
            if (aActive) return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(TEXTURE_INDEX),
                TextureFactory.builder()
                    .addIcon(ScreenON)
                    .extFacing()
                    .build(),
                TextureFactory.builder()
                    .addIcon(ScreenON)
                    .extFacing()
                    .glow()
                    .build() };
            return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(TEXTURE_INDEX), TextureFactory.builder()
                .addIcon(ScreenOFF)
                .extFacing()
                .build() };
        }
        return new ITexture[] { Textures.BlockIcons.getCasingTextureForId(TEXTURE_INDEX) };
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister aBlockIconRegister) {
        ScreenON = Textures.BlockIcons.custom(Mods.GregTech.resourceDomain, "iconsets/GODFORGE_MODULE_ACTIVE");
        ScreenOFF = Textures.BlockIcons.custom(Mods.GregTech.resourceDomain, "iconsets/SCREEN_OFF");
        super.registerIcons(aBlockIconRegister);
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        writeVoltage(aNBT);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        if (hasExpandedParallelPower()) writeVoltage(tag);
    }

    private void writeVoltage(NBTTagCompound tag) {
        tag.setLong("AICProcessingVoltage", getProcessingVoltage());
        if (hasExpandedParallelPower()) tag.setBoolean("AICVoltageLimitApplied", true);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        // A saved connection never proves that the controller is still present or has a free socket.
        isConnected = false;
        processingVoltage = 0;
        if (aNBT.hasKey("AICProcessingVoltage")) {
            long saved = aNBT.getLong("AICProcessingVoltage");
            // Only migrate the old default once. Explicitly choosing 2G in the new panel must survive a reload.
            if (hasExpandedParallelPower() && !aNBT.getBoolean("AICVoltageLimitApplied") && saved == LEGACY_VOLTAGE) {
                saved = TierEU.RECIPE_MAX;
            }
            processingVoltage = Math.max(1L, saved);
        }
    }
}
