package com.MessTech.common.machine.AIC;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.isAir;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static gregtech.api.util.GTStructureUtility.chainAllGlasses;
import static gregtech.api.util.GTStructureUtility.ofFrame;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.gui.MTAICGui;
import com.MessTech.common.machine.Base.MTWirelessMultiMachineBase;
import com.MessTech.common.util.MTStructureBlocks;
import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.util.Vec3Impl;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.modularui2.GTGuiTheme;
import gregtech.api.modularui2.GTGuiThemes;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.threads.RunnableMachineUpdate;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import team.chisel.init.ChiselBlocks;
import tectech.thing.casing.TTCasingsContainer;
import tectech.thing.metaTileEntity.multi.base.render.TTRenderedExtendedFacingTexture;

/**
 * 集成工业系统（Automated Industry Complex，AIC）—— UIV 级多方块与模块连接控制器。
 * <p>
 * 结构数据在 {@link AICStructureString}（145 x 43 x 41，tower-first 扫描）。本类负责：
 * <ul>
 * <li>结构 piece 注册与方块映射（Chisel / GT5U / 原版；后续用自建 AIC 机壳替换部分占位）；</li>
 * <li>仓室位（0..6 字母）、控制器偏移与 8/12/16 模块连接；</li>
 * <li>神锻风格 GUI、环动画控制、自动搭建与状态持久化。</li>
 * </ul>
 * 三道旋转环是独立结构 piece（神锻 T1/T2/T3 机壳），成型时清空并交给 TESR 动态渲染，结构失效/拆除时复原；
 * 各模块独立加工和无线扣电；控制器按环等级解锁模块连接数量。
 * <p>
 * 方块映射（字母见 AICStructureString 文件头）：
 * <ul>
 * <li>A 鎏白装甲板 - 原版 石英块 Blocks.quartz_block:0（纯白）</li>
 * <li>B 曜黑舱壳 - 原版 煤炭块 Blocks.coal_block:0（纯黑）</li>
 * <li>C 暗铁结构钢 - GT5U 黑钢框架（ofFrame(Materials.BlackSteel)）</li>
 * <li>D 赤金饰条 - 原版 金块 Blocks.gold_block:0（纯金）</li>
 * <li>E 能量辉光槽 - 原版 萤石 Blocks.glowstone:0（暖光）</li>
 * <li>F 观察窗玻璃 - GT5U chainAllGlasses()（BOROGLASS 通道）</li>
 * <li>G 模组舱体 - 原版 石英块（纯白）</li>
 * <li>H 模组接口 - 原版 煤炭块（曜黑）</li>
 * <li>I 警戒黄 - Chisel factoryblock:6（Yellow-Black Hazard Block）</li>
 * <li>J 散热鳍片 - 原版 煤炭块（曜黑）</li>
 * <li>K 超导绕组铜 - 原版 金块（赤金）</li>
 * <li>L 绕组辉光 - Chisel technical:8（Glowing Vents）</li>
 * <li>M 环笼白梁 - 原版 石英块（纯白）</li>
 * <li>N 无线能量穹顶 - 原版 金块（赤金）</li>
 * <li>O 等离子接口 - Chisel neonite:14（Orange Glow）</li>
 * <li>P..T 模块徽记 - Chisel hexPlating:14/2/4/6/13（橙/绿/蓝/青/紫）</li>
 * <li>U 舷号标记 - 原版 石英块（纯白）</li>
 * <li>V 舰艏金辉 - Chisel neonite:11（Yellow Glow）</li>
 * <li>W 舱内货箱 - Chisel factoryblock:9（Fancy Metal Box）</li>
 * <li>7 神锻机壳 meta0（Trim） - 模块位包边 / 模块槽 / 奇点方块 / 接口面板包边</li>
 * <li>9 神锻机壳 meta3（Outer） - 模块 5×5 背景 / 接口面板底板</li>
 * <li>0 模块槽 ×16（4 道模块肋环 × 4 方向，单格凸出，fallback 奇点强化恒星屏蔽机壳）</li>
 * <li>1 通用仓室位 ×4（接口面板，不限定仓型，fallback Stellar Energy Siphon Casing）</li>
 * </ul>
 */
public class MTAIC extends MTWirelessMultiMachineBase<MTAIC> implements ISurvivalConstructable {

    // region Structure pieces and offsets

    private static final String STRUCTURE_PIECE_MAIN = AICStructureString.PIECE_MAIN;

    // 三道环是独立的结构 piece（像神锻那样：实体环 / 空气校验环两份形状），成型时清空、关闭时复原。
    private static final String[] STRUCTURE_PIECE_RING = { "ring_1", "ring_2", "ring_3" };
    private static final String[] STRUCTURE_PIECE_RING_AIR = { "ring_1_air", "ring_2_air", "ring_3_air" };

    /** 结构定义里环带字母：神锻 T1/T2/T3 的 Graviton Flow Modulator 机壳。 */
    private static final int[] RING_CASING_META = { 5, 6, 7 };

    /** AIC 固定 16 个模块槽（4 道肋环 × 4 方向）。 */
    public static final int MAX_MODULE_COUNT = 16;

    /** 通过模块 hatch 连接的模块机器（神锻 moduleHatches 的对应物）。 */
    private final List<MTEAICModuleBase> moduleHatches = new ArrayList<>();
    /** Keep the previous grants alive while StructureLib repopulates the candidate list. */
    private final List<MTEAICModuleBase> connectedModules = new ArrayList<>();

    /** 已解锁的环等级（1..3）；0 表示尚未成型。 */
    private int ringTier;
    /** 成型后为 true：实体环已清空，由 TESR 绘制动态环 + 核心球。 */
    private boolean rendererActive;
    private boolean ringRotationEnabled = true;
    private ExtendedFacing ringFacing;
    private boolean waitingForChunks;
    private final List<RingBlock> pendingRingBlocks = new ArrayList<>();
    private final List<RingBlock> storedRingBlocks = new ArrayList<>();

    private record RingBlock(int x, int y, int z, char material) {

        Block block() {
            return switch (material) {
                case 'D' -> Blocks.gold_block;
                case 'E' -> Blocks.glowstone;
                default -> TTCasingsContainer.GodforgeCasings;
            };
        }

        int meta() {
            return switch (material) {
                case 'X' -> 5;
                case 'Y' -> 6;
                case 'Z' -> 7;
                default -> 0;
            };
        }
    }

    /** '~' 控制器在原始扫描中的偏移（由 AICStructureString 生成时写入）。 */
    private static final int HORIZONTAL_OFFSET = AICStructureString.HORIZONTAL_OFFSET;
    private static final int VERTICAL_OFFSET = AICStructureString.VERTICAL_OFFSET;
    /**
     * 深度偏移。StructureLib 的 C 轴是 F-->B（从正面指向背面），而 AIC 的扫描数据是 preview 的 Z 顺序；
     * 若直接用 raw Z 下标（38），船体会落到控制器的 +Z（玩家一侧）。这里把每个 piece 的 Z 切片反转，
     * 偏移相应改成 (DEPTH-1) - 38 = 2，世界坐标就回到 preview 坐标（控制器 (8,15,38)，船体向 -Z 展开）。
     */
    private static final int DEPTH_OFFSET = AICStructureString.DEPTH - 1 - AICStructureString.DEPTH_OFFSET;

    /** 反转 tower-first shape 的深度（Z）切片顺序，配合 {@link #DEPTH_OFFSET} 把 C 轴对齐到 -Z。 */
    private static String[][] reverseDepth(String[][] shape) {
        final String[][] out = new String[shape.length][];
        for (int y = 0; y < shape.length; y++) {
            final String[] rows = shape[y];
            final String[] reversed = new String[rows.length];
            for (int z = 0; z < rows.length; z++) {
                reversed[z] = rows[rows.length - 1 - z];
            }
            out[y] = reversed;
        }
        return out;
    }

    // endregion

    // region Structure definition

    private static final IStructureDefinition<MTAIC> STRUCTURE_DEFINITION = buildStructureDefinition();

    private static IStructureDefinition<MTAIC> buildStructureDefinition() {
        final int casingIndex = Casings.UIVMachineCasing.textureId;
        return StructureDefinition.<MTAIC>builder()
            .addShape(STRUCTURE_PIECE_MAIN, transpose(reverseDepth(AICStructureString.shape())))
            .addShape(STRUCTURE_PIECE_RING[0], transpose(reverseDepth(AICRingStructure.RING[0])))
            .addShape(STRUCTURE_PIECE_RING_AIR[0], transpose(reverseDepth(AICRingStructure.RING_AIR[0])))
            .addShape(STRUCTURE_PIECE_RING[1], transpose(reverseDepth(AICRingStructure.RING[1])))
            .addShape(STRUCTURE_PIECE_RING_AIR[1], transpose(reverseDepth(AICRingStructure.RING_AIR[1])))
            .addShape(STRUCTURE_PIECE_RING[2], transpose(reverseDepth(AICRingStructure.RING[2])))
            .addShape(STRUCTURE_PIECE_RING_AIR[2], transpose(reverseDepth(AICRingStructure.RING_AIR[2])))
            // ---- 舰体 / 装饰方块 ----
            .addElement('A', ofBlock(Blocks.quartz_block, 0))
            .addElement('B', ofBlock(Blocks.coal_block, 0))
            .addElement('C', ofFrame(Materials.BlackSteel))
            .addElement('D', ofBlock(Blocks.gold_block, 0))
            .addElement('E', ofBlock(Blocks.glowstone, 0))
            .addElement('F', chainAllGlasses())
            .addElement('G', ofBlock(Blocks.quartz_block, 0))
            .addElement('H', ofBlock(Blocks.coal_block, 0))
            .addElement('I', chiselBlock(ChiselBlocks.factoryblock, 6))
            .addElement('J', ofBlock(Blocks.coal_block, 0))
            .addElement('K', ofBlock(Blocks.gold_block, 0))
            .addElement('L', chiselBlock(ChiselBlocks.technical, 8))
            .addElement('M', ofBlock(Blocks.quartz_block, 0))
            .addElement('N', ofBlock(Blocks.gold_block, 0))
            .addElement('O', chiselBlock(ChiselBlocks.neonite, 14))
            .addElement('P', chiselBlock(ChiselBlocks.hexPlating, 14))
            .addElement('Q', chiselBlock(ChiselBlocks.hexPlating, 2))
            .addElement('R', chiselBlock(ChiselBlocks.hexPlating, 4))
            .addElement('S', chiselBlock(ChiselBlocks.hexPlating, 6))
            .addElement('T', chiselBlock(ChiselBlocks.hexPlating, 13))
            .addElement('U', ofBlock(Blocks.quartz_block, 0))
            .addElement('V', chiselBlock(ChiselBlocks.neonite, 11))
            .addElement('W', chiselBlock(ChiselBlocks.factoryblock, 9))
            // X/Y/Z: 环 I/II/III 的环带（神锻三级 Graviton Flow Modulator 机壳）
            .addElement('X', ofBlock(TTCasingsContainer.GodforgeCasings, RING_CASING_META[0]))
            .addElement('Y', ofBlock(TTCasingsContainer.GodforgeCasings, RING_CASING_META[1]))
            .addElement('Z', ofBlock(TTCasingsContainer.GodforgeCasings, RING_CASING_META[2]))
            // 7: 控制器旁的突出接口面板底板（UIV 级结构机壳，仓室集中安装在它上面）
            .addElement('7', ofBlock(TTCasingsContainer.GodforgeCasings, 0))
            .addElement('9', ofBlock(TTCasingsContainer.GodforgeCasings, 3))
            // '-': 环 AIR 校验 piece 的"必须为空气"格。
            .addElement('-', isAir())
            // 8: 预留空气，成型后由主机放置并持有渲染锚点。
            .addElement('8', new AICCoreSlot())
            // ---- 仓室占位（0..6，后续换成真正的 hatch / 模块元素）----
            // '0'：16 个模块槽（4 道肋环 × 4 方向），只接受 AIC 模块机器（神锻 moduleElement 的对应物）。
            .addElement(
                '0',
                HatchElementBuilder.<MTAIC>builder()
                    .atLeast(AICModuleHatchElement.Module)
                    .casingIndex(Casings.SingularityReinforcedStellarShieldingCasing.textureId)
                    .hint(1)
                    .buildAndChain(
                        ofBlock(
                            Casings.SingularityReinforcedStellarShieldingCasing.getBlock(),
                            Casings.SingularityReinforcedStellarShieldingCasing.getBlockMeta())))
            // '1'：控制器旁接口面板的 4 个通用仓室位，不限定具体仓型；空位显示 Stellar Energy Siphon Casing。
            .addElement(
                '1',
                hatchGroup(
                    2,
                    // casingIndex 与 fallback 都用 Stellar Energy Siphon Casing（GodforgeCasings meta4，964）：
                    // 空位与面板背景（meta3/963）区分开，装上的仓室也按同一套贴图染色。
                    Casings.StellarEnergySiphonCasing,
                    Casings.StellarEnergySiphonCasing,
                    HatchElement.InputBus,
                    HatchElement.OutputBus,
                    HatchElement.InputHatch,
                    HatchElement.OutputHatch))
            .build();
    }

    /**
     * Chisel 方块是可选的：若某个 @ObjectHolder 字段没有注入（例如注册名与字段名不同），退回到 UIV 机壳，
     * 而不是让 StructureLib 的 ofBlock 抛 IllegalArgumentException 导致整个 mod 加载失败。
     * （Chisel 的 circuits 字段就注册为 futuraCircuit，直接引用会得到 null。）
     */
    private static IStructureElement<MTAIC> chiselBlock(net.minecraft.block.Block block, int meta) {
        return MTStructureBlocks.ofBlockOrAir(
            MTStructureBlocks.BlockCandidate.of(block, meta),
            MTStructureBlocks.BlockCandidate
                .of(Casings.UIVMachineCasing.getBlock(), Casings.UIVMachineCasing.getBlockMeta()));
    }

    /**
     * 一个仓室占位元素：允许列出的仓室，否则放 casing 方块。casingIndex / hint 与 tooltip 分组一致。
     * <p>
     * TODO: '0' 的 16 个模块槽在制造舱子机器定义之后改成模块控制器 adder。
     */
    @SafeVarargs
    private static IStructureElement<MTAIC> hatchGroup(int hint, Casings casing, Casings fallback,
        IHatchElement<? super MTAIC>... elements) {
        return HatchElementBuilder.<MTAIC>builder()
            .atLeast(elements)
            .casingIndex(casing.textureId)
            .hint(hint)
            .buildAndChain(ofBlock(fallback.getBlock(), fallback.getBlockMeta()));
    }

    // endregion

    // region Construction / lifecycle

    public MTAIC(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTAIC(String aName) {
        super(aName);
    }

    @Override
    public IStructureDefinition<MTAIC> getStructureDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    public boolean checkStructure(boolean forceReset, IGregTechTileEntity base) {
        if (base.isServerSide() && !areStructureChunksLoaded()) {
            waitingForChunks = true;
            disconnectAllModules();
            return mMachine;
        }
        return super.checkStructure(forceReset, base);
    }

    private boolean areStructureChunksLoaded() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null) return false;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int x : new int[] { -HORIZONTAL_OFFSET, AICStructureString.WIDTH - 1 - HORIZONTAL_OFFSET }) {
            for (int y : new int[] { -VERTICAL_OFFSET, AICStructureString.HEIGHT - 1 - VERTICAL_OFFSET }) {
                for (int z : new int[] { -DEPTH_OFFSET, AICStructureString.DEPTH - 1 - DEPTH_OFFSET }) {
                    final Vec3Impl offset = getExtendedFacing().getWorldOffset(new Vec3Impl(x, y, z));
                    minX = Math.min(minX, base.getXCoord() + offset.get0());
                    maxX = Math.max(maxX, base.getXCoord() + offset.get0());
                    minZ = Math.min(minZ, base.getZCoord() + offset.get2());
                    maxZ = Math.max(maxZ, base.getZCoord() + offset.get2());
                }
            }
        }
        return base.getWorld()
            .checkChunksExist(minX, 0, minZ, maxX, 255, maxZ);
    }

    @Override
    public boolean onWrenchRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer player, float x,
        float y, float z, ItemStack tool) {
        if (rendererActive || !pendingRingBlocks.isEmpty()) return false;
        return super.onWrenchRightClick(side, wrenchingSide, player, x, y, z, tool);
    }

    @Override
    public void setExtendedFacing(ExtendedFacing facing) {
        if (rendererActive || (pendingRingBlocks != null && !pendingRingBlocks.isEmpty())) return;
        super.setExtendedFacing(facing);
    }

    @Override
    public IAlignmentLimits getAlignmentLimits() {
        final IAlignmentLimits limits = super.getAlignmentLimits();
        return (direction, rotation, flip) -> limits.isNewExtendedFacingValid(direction, rotation, flip)
            && ((!rendererActive && (pendingRingBlocks == null || pendingRingBlocks.isEmpty()))
                || ExtendedFacing.of(direction, rotation, flip) == getExtendedFacing());
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        moduleHatches.clear();
        if (!areStructureChunksLoaded()) {
            waitingForChunks = true;
            errors.add(StructureErrorRegistry.BLOCK_NOT_LOADED);
            return;
        }
        waitingForChunks = false;
        restorePendingRingBlocks();
        if (!pendingRingBlocks.isEmpty()) {
            errors.add(StructureErrors.of("machine.aic.structure.ring_obstructed"));
            return;
        }
        final boolean wasActive = rendererActive;
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET, errors)) {
            if (wasActive) deactivateRenderer();
            return;
        }
        checkHasAnyInput(errors);
        checkHasAnyOutput(errors);
        if (!errors.isEmpty()) {
            if (wasActive) deactivateRenderer();
            return;
        }

        if (!wasActive) {
            // 成型前：环 I 必须实体存在；环 II/III 可选，检测到几级就解锁几级（神锻式）。
            if (!checkRingPiece(0, errors)) return;
            int detected = 1;
            for (int tier = 1; tier < AICRingStructure.RING_COUNT; tier++) {
                if (checkRingPiece(tier, new ArrayList<>())) {
                    detected = tier + 1;
                } else {
                    break;
                }
            }
            ringTier = detected;
            if (!activateRenderer()) errors.add(StructureErrors.of("machine.aic.structure.ring_obstructed"));
            return;
        }

        // 成型后：环区域必须是空气；玩家在空位补建下一级实体环即可在线升级（神锻式）。
        for (int tier = 0; tier < ringTier; tier++) {
            if (!checkRingAirPiece(tier, errors)) {
                deactivateRenderer();
                return;
            }
        }
        while (ringTier < AICRingStructure.RING_COUNT) {
            final int next = ringTier;
            if (checkRingPiece(next, new ArrayList<>())) {
                if (!captureRing(next)) {
                    deactivateRenderer();
                    errors.add(StructureErrors.of("machine.aic.structure.ring_obstructed"));
                    return;
                }
                ringTier = next + 1;
                markDirty();
            } else break;
        }
        if (!updateRendererTile()) {
            deactivateRenderer();
            errors.add(StructureErrors.of("machine.aic.structure.ring_obstructed"));
        }
    }

    @Override
    protected void onStructureCheckFinished(IGregTechTileEntity base) {
        super.onStructureCheckFinished(base);
        // The socket probe has one stable priority order, independent of StructureLib's traversal order.
        if (mMachine) probeModuleSockets();
        updateModuleConnections();
    }

    /** @return 当前已连接的模块机器列表（结构扫描时由模块 hatch 填充）。 */
    public List<MTEAICModuleBase> getModuleHatches() {
        return moduleHatches;
    }

    public int getRingTier() {
        return rendererActive ? ringTier : 0;
    }

    /** Main structure and ring I unlock eight sockets; subsequent rings add four each. */
    public int getModuleLimit() {
        return rendererActive ? Math.min(MAX_MODULE_COUNT, 4 + 4 * ringTier) : 0;
    }

    public int getConnectedModuleCount() {
        int count = 0;
        for (MTEAICModuleBase module : moduleHatches) {
            if (module != null && module.isConnected()) count++;
        }
        return count;
    }

    public boolean isRingRotationEnabled() {
        return ringRotationEnabled;
    }

    public void setRingRotationEnabled(boolean enabled) {
        if (ringRotationEnabled == enabled) return;
        ringRotationEnabled = enabled;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) {
            markDirty();
            updateRendererTile();
        }
    }

    @Override
    protected MTEMultiBlockBaseGui<?> getGui() {
        return new MTAICGui(this);
    }

    @Override
    public GTGuiTheme getGuiTheme() {
        return GTGuiThemes.GORGE;
    }

    /** 模块 hatch adder，对应神锻的 MTEForgeOfGods#addModuleToMachineList。 */
    public boolean addModuleToMachineList(IGregTechTileEntity tileEntity, int baseCasingIndex) {
        if (tileEntity == null) return false;
        final IMetaTileEntity metaTileEntity = tileEntity.getMetaTileEntity();
        if (metaTileEntity instanceof MTEAICModuleBase module) {
            if (!moduleHatches.contains(module)) {
                moduleHatches.add(module);
            }
            return true;
        }
        return false;
    }

    /** @return 某一模块组的已连接模块数量（神锻 composition 分类的对应实现）。 */
    public int getModuleCount(AICModuleGroup group) {
        int count = 0;
        for (MTEAICModuleBase module : moduleHatches) {
            if (module != null && module.getModuleGroup() == group) count++;
        }
        return count;
    }

    /**
     * 成型且正在运转时，按稳定的模块槽扫描顺序连接环等级允许的 8/12/16 个模块；其余模块待机。
     * <p>
     * 与神锻一致：{@code MTEForgeOfGods#onPostTick} 只在 {@code data.getInternalBattery() > 0}（炉子真正在烧）
     * 时调用 {@code module.connect()}，电池耗尽时 {@code reduceBattery} 会把模块全部 disconnect。这里的"运转"
     * 就是 GT 的 active 状态：{@code MTEMultiBlockBase#onPostTick} 用 {@code mMaxProgresstime > 0} 设置
     * {@code IGregTechTileEntity#isActive()}，所以控制器必须有成功的 {@link #checkProcessing()} 在跑。
     */
    private void updateModuleConnections() {
        final boolean controllerRunning = !waitingForChunks && rendererActive
            && mMachine
            && getBaseMetaTileEntity() != null
            && getBaseMetaTileEntity().isActive();
        if (!controllerRunning) {
            disconnectAllModules();
            return;
        }
        List<MTEAICModuleBase> next = moduleHatches.subList(0, Math.min(getModuleLimit(), moduleHatches.size()));
        for (MTEAICModuleBase previous : connectedModules) {
            if (!next.contains(previous)) previous.disconnect();
        }
        connectedModules.clear();
        connectedModules.addAll(next);
        for (MTEAICModuleBase module : connectedModules) module.connect();
    }

    private void disconnectAllModules() {
        for (MTEAICModuleBase module : connectedModules) module.disconnect();
        connectedModules.clear();
    }

    private int machineUpdateCooldown;
    private boolean machineUpdatePending;

    @Override
    public void onMachineBlockUpdate() {
        // 模块建造会经 GT 机器方块洪泛反复打到控制器；全结构扫描 2 万+格，5 秒限流一次。
        if (machineUpdateCooldown > 0) {
            machineUpdatePending = true;
            return;
        }
        machineUpdateCooldown = 100;
        super.onMachineBlockUpdate();
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (aBaseMetaTileEntity.isServerSide() && aTick % 20 == 0) {
            if (!areStructureChunksLoaded()) {
                waitingForChunks = true;
                disconnectAllModules();
            } else if (waitingForChunks || !pendingRingBlocks.isEmpty()) {
                checkStructure(true, aBaseMetaTileEntity);
            }
        }
        if (aBaseMetaTileEntity.isServerSide() && waitingForChunks) {
            aBaseMetaTileEntity.setActive(false);
            return;
        }
        final boolean wasRunning = aBaseMetaTileEntity.isActive();
        super.onPostTick(aBaseMetaTileEntity, aTick);
        if (!aBaseMetaTileEntity.isServerSide()) return;
        if (machineUpdateCooldown > 0) machineUpdateCooldown--;
        if (machineUpdateCooldown == 0 && machineUpdatePending) {
            machineUpdatePending = false;
            onMachineBlockUpdate();
        }
        // GT 的配方检查是事件驱动的，而控制器没有配方输入、没有仓室会 push 检查请求：
        // 成型后在这里主动补一次，让 1 秒控制周期一直续上（active 状态 = 模块连接条件）。
        if (!waitingForChunks && mMachine && mMaxProgresstime <= 0 && aBaseMetaTileEntity.isAllowedToWork()) {
            checkRecipe();
        }
        // 每 20 tick：先直接探 16 个模块槽（不触发全结构扫描），再同步连接状态。
        if (aTick % 20 == 0) {
            probeModuleSockets();
            if (mMachine && rendererActive && !updateRendererTile()) checkStructure(true, aBaseMetaTileEntity);
        }
        if (aTick % 20 == 0 || wasRunning != aBaseMetaTileEntity.isActive()) updateModuleConnections();
    }

    /** 直接探测 16 个模块槽上的模块控制器，避免依赖 GT 机器方块洪泛（原版/Chisel 方块会断路）。 */
    private void probeModuleSockets() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null) return;
        final List<MTEAICModuleBase> detected = new ArrayList<>();
        for (Vec3Impl abc : MODULE_SOCKET_OFFSETS) {
            final Vec3Impl offset = getExtendedFacing().getWorldOffset(abc);
            if (!base.getWorld()
                .blockExists(
                    base.getXCoord() + offset.get0(),
                    base.getYCoord() + offset.get1(),
                    base.getZCoord() + offset.get2()))
                continue;
            final TileEntity tile = base.getWorld()
                .getTileEntity(
                    base.getXCoord() + offset.get0(),
                    base.getYCoord() + offset.get1(),
                    base.getZCoord() + offset.get2());
            if (!(tile instanceof IGregTechTileEntity gte)) continue;
            final IMetaTileEntity mte = gte.getMetaTileEntity();
            if (mte instanceof MTEAICModuleBase module && !detected.contains(module)) {
                detected.add(module);
            }
        }
        moduleHatches.clear();
        moduleHatches.addAll(detected);
    }

    /** 结构数据里 16 个 '0' 相对控制器的 (A,B,C)。 */
    private static final List<Vec3Impl> MODULE_SOCKET_OFFSETS = collectModuleSocketOffsets();

    private static List<Vec3Impl> collectModuleSocketOffsets() {
        final List<Vec3Impl> out = new ArrayList<>();
        final String[][] shape = AICStructureString.shape();
        for (int y = 0; y < shape.length; y++) {
            final String[] layer = shape[y];
            for (int z = 0; z < layer.length; z++) {
                final String row = layer[z];
                for (int x = 0; x < row.length(); x++) {
                    if (row.charAt(x) == '0') out.add(
                        new Vec3Impl(
                            x - HORIZONTAL_OFFSET,
                            y - VERTICAL_OFFSET,
                            AICStructureString.DEPTH - 1 - z - DEPTH_OFFSET));
                }
            }
        }
        return out;
    }

    private static int[] RING_OFFSETS(int tier) {
        return AICRingStructure.OFFSETS[tier];
    }

    private boolean checkRingPiece(int tier, List<StructureError> errors) {
        final int[] offset = RING_OFFSETS(tier);
        return checkPiece(STRUCTURE_PIECE_RING[tier], offset[0], offset[1], offset[2], errors);
    }

    private boolean checkRingAirPiece(int tier, List<StructureError> errors) {
        final int[] offset = RING_OFFSETS(tier);
        return checkPiece(STRUCTURE_PIECE_RING_AIR[tier], offset[0], offset[1], offset[2], errors);
    }

    private List<RingBlock> ringBlocks(int tier) {
        final List<RingBlock> blocks = new ArrayList<>();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        final ExtendedFacing facing = ringFacing == null ? getExtendedFacing() : ringFacing;
        final String[][] shape = AICRingStructure.RING[tier];
        final int[] origin = RING_OFFSETS(tier);
        for (int y = 0; y < shape.length; y++) {
            for (int z = 0; z < shape[y].length; z++) {
                final String row = shape[y][z];
                for (int x = 0; x < row.length(); x++) {
                    final char material = row.charAt(x);
                    if (material == ' ') continue;
                    final Vec3Impl offset = facing.getWorldOffset(
                        new Vec3Impl(x - origin[0], y - origin[1], shape[y].length - 1 - z - origin[2]));
                    blocks.add(
                        new RingBlock(
                            base.getXCoord() + offset.get0(),
                            base.getYCoord() + offset.get1(),
                            base.getZCoord() + offset.get2(),
                            material));
                }
            }
        }
        return blocks;
    }

    /** Only remove verified ring blocks, and keep a ledger of every successful removal. */
    private boolean captureRing(int tier) {
        final var world = getBaseMetaTileEntity().getWorld();
        final List<RingBlock> blocks = ringBlocks(tier);
        for (RingBlock cell : blocks) {
            if (!world.blockExists(cell.x, cell.y, cell.z) || world.getBlock(cell.x, cell.y, cell.z) != cell.block()
                || world.getBlockMetadata(cell.x, cell.y, cell.z) != cell.meta()
                || world.getTileEntity(cell.x, cell.y, cell.z) != null) return false;
        }
        final boolean wasEnabled = RunnableMachineUpdate.isEnabled();
        RunnableMachineUpdate.setEnabled(false);
        try {
            for (RingBlock cell : blocks) {
                if (!world.setBlock(cell.x, cell.y, cell.z, Blocks.air, 0, 2)) return false;
                storedRingBlocks.add(cell);
                markDirty();
            }
        } finally {
            RunnableMachineUpdate.setEnabled(wasEnabled);
        }
        return true;
    }

    /** 成型：清空实体环，交给 TESR 画动态环 + 核心球。 */
    private boolean activateRenderer() {
        ringFacing = getExtendedFacing();
        for (int tier = 0; tier < ringTier; tier++) {
            if (!captureRing(tier)) {
                deactivateRenderer();
                return false;
            }
        }
        rendererActive = true;
        markDirty();
        if (updateRendererTile()) return true;
        deactivateRenderer();
        return false;
    }

    /** 失效 / 拆除：把实体环复原回世界，关闭 TESR。 */
    private void deactivateRenderer() {
        pendingRingBlocks.addAll(storedRingBlocks);
        storedRingBlocks.clear();
        if (rendererActive) {
            final IGregTechTileEntity base = getBaseMetaTileEntity();
            AICCoreSlot.remove(base, rendererPosition(base));
        }
        rendererActive = false;
        markDirty();
        disconnectAllModules();
        restorePendingRingBlocks();
    }

    private void restorePendingRingBlocks() {
        if (pendingRingBlocks.isEmpty()) {
            if (!rendererActive) ringFacing = null;
            return;
        }
        final var world = getBaseMetaTileEntity().getWorld();
        final boolean wasEnabled = RunnableMachineUpdate.isEnabled();
        RunnableMachineUpdate.setEnabled(false);
        try {
            for (Iterator<RingBlock> it = pendingRingBlocks.iterator(); it.hasNext();) {
                final RingBlock cell = it.next();
                if (!world.blockExists(cell.x, cell.y, cell.z)) continue;
                if (world.getBlock(cell.x, cell.y, cell.z) != Blocks.air
                    || world.getTileEntity(cell.x, cell.y, cell.z) != null) continue;
                if (world.setBlock(cell.x, cell.y, cell.z, cell.block(), cell.meta(), 2)) {
                    it.remove();
                    markDirty();
                }
            }
        } finally {
            RunnableMachineUpdate.setEnabled(wasEnabled);
        }
        if (pendingRingBlocks.isEmpty() && !rendererActive) ringFacing = null;
    }

    private ExtendedFacing rendererFacing() {
        return ringFacing == null ? getExtendedFacing() : ringFacing;
    }

    private Vec3Impl rendererPosition(IGregTechTileEntity base) {
        // Mid-ring centre relative to the controller, after reversing the depth slices.
        Vec3Impl offset = rendererFacing().getWorldOffset(new Vec3Impl(105, -11, 18));
        return new Vec3Impl(
            base.getXCoord() + offset.get0(),
            base.getYCoord() + offset.get1(),
            base.getZCoord() + offset.get2());
    }

    private boolean updateRendererTile() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (!rendererActive || base == null || !base.isServerSide() || base.getWorld() == null) return false;
        TileEntityAICCore core = AICCoreSlot.claim(base, rendererPosition(base));
        if (core == null) return false;
        core.setRendererState(ringTier, rendererFacing(), ringRotationEnabled);
        return true;
    }

    boolean ownsRenderer(int x, int y, int z) {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (!rendererActive || base == null) return false;
        Vec3Impl position = rendererPosition(base);
        return position.get0() == x && position.get1() == y && position.get2() == z;
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        if (!hintsOnly && !pendingRingBlocks.isEmpty()) return;
        if (!rendererActive) {
            buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET);
        }
        // stackSize.stackSize = 要搭建的环等级（1..3），和神锻的环 piece 一致。
        final int tiers = Math
            .max(1, Math.min(AICRingStructure.RING_COUNT, stackSize == null ? 1 : stackSize.stackSize));
        for (int tier = rendererActive ? ringTier : 0; tier < tiers; tier++) {
            buildPiece(
                STRUCTURE_PIECE_RING[tier],
                stackSize,
                hintsOnly,
                RING_OFFSETS(tier)[0],
                RING_OFFSETS(tier)[1],
                RING_OFFSETS(tier)[2]);
        }
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (!pendingRingBlocks.isEmpty() || !areStructureChunksLoaded()) return 0;
        if (!rendererActive) {
            final int built = survivalBuildPiece(
                STRUCTURE_PIECE_MAIN,
                stackSize,
                HORIZONTAL_OFFSET,
                VERTICAL_OFFSET,
                DEPTH_OFFSET,
                elementBudget,
                env,
                false,
                false);
            // -1 means this piece is complete; continue with the next piece.
            if (built >= 0) return built;
        }
        final int tiers = Math
            .max(1, Math.min(AICRingStructure.RING_COUNT, stackSize == null ? 1 : stackSize.stackSize));
        for (int tier = rendererActive ? ringTier : 0; tier < tiers; tier++) {
            final int pieceBuilt = survivalBuildPiece(
                STRUCTURE_PIECE_RING[tier],
                stackSize,
                RING_OFFSETS(tier)[0],
                RING_OFFSETS(tier)[1],
                RING_OFFSETS(tier)[2],
                elementBudget,
                env,
                false,
                false);
            if (pieceBuilt >= 0) return pieceBuilt;
        }
        return -1;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTAIC(mName);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GT_MACHINES_GOD_FORGE_LOOP;
    }

    // endregion

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        if (aBaseMetaTileEntity.isServerSide()) {
            if (ringFacing == null && rendererActive) ringFacing = getExtendedFacing();
            if (rendererActive && storedRingBlocks.isEmpty()) {
                // Older saves only recorded the hidden ring tier.
                for (int tier = 0; tier < ringTier; tier++) storedRingBlocks.addAll(ringBlocks(tier));
                markDirty();
            }
        }
        // 无线电网供电：机器没有能源仓，默认开启无线模式。
        setEnableWirelessFunc(true);
        setEnableWireless(true);
    }

    /**
     * AIC 控制器不加工物品，但必须真的"运转"：{@code MTEMultiBlockBase#onPostTick} 用
     * {@code mMaxProgresstime > 0} 设置机器的 active 状态，而模块只在控制器 active 时才会被连接
     * （见 {@link #updateModuleConnections()}）。所以这里让控制器跑一个无输入、无输出、不耗电的 1 秒控制周期，
     * 一直保持 active；各模块的电力由它们自己的无线电网路径扣。
     * <p>
     * 只返回 CYCLE_IDLE 是不够的：CYCLE_IDLE 不会设置 {@code mMaxProgresstime}，控制器永远不进入 active 状态。
     */
    @Override
    public CheckRecipeResult checkProcessing() {
        if (!mMachine || waitingForChunks || !rendererActive) return CheckRecipeResultRegistry.NO_RECIPE;
        mMaxProgresstime = 20;
        mProgresstime = 0;
        mEUt = 0;
        mEfficiency = 10000;
        mEfficiencyIncrease = 10000;
        mOutputItems = null;
        mOutputFluids = null;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setBoolean("AICRendererActive", rendererActive);
        aNBT.setByte("AICRingTier", (byte) ringTier);
        aNBT.setBoolean("AICRingRotation", ringRotationEnabled);
        if (ringFacing != null) aNBT.setInteger("AICRingFacing", ringFacing.getIndex());
        aNBT.setTag("AICStoredRingBlocks", writeRingBlocks(storedRingBlocks));
        aNBT.setTag("AICPendingRingBlocks", writeRingBlocks(pendingRingBlocks));
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        rendererActive = aNBT.getBoolean("AICRendererActive");
        ringTier = Math.max(0, Math.min(AICRingStructure.RING_COUNT, aNBT.getByte("AICRingTier")));
        if (rendererActive && ringTier <= 0) ringTier = 1;
        ringRotationEnabled = !aNBT.hasKey("AICRingRotation") || aNBT.getBoolean("AICRingRotation");
        ringFacing = aNBT.hasKey("AICRingFacing") ? ExtendedFacing.byIndex(aNBT.getInteger("AICRingFacing")) : null;
        readRingBlocks(aNBT.getTagList("AICStoredRingBlocks", 10), storedRingBlocks);
        readRingBlocks(aNBT.getTagList("AICPendingRingBlocks", 10), pendingRingBlocks);
    }

    private static NBTTagList writeRingBlocks(List<RingBlock> blocks) {
        final NBTTagList list = new NBTTagList();
        for (RingBlock cell : blocks) {
            final NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("x", cell.x);
            tag.setInteger("y", cell.y);
            tag.setInteger("z", cell.z);
            tag.setByte("material", (byte) cell.material);
            list.appendTag(tag);
        }
        return list;
    }

    private static void readRingBlocks(NBTTagList list, List<RingBlock> blocks) {
        blocks.clear();
        for (int i = 0; i < list.tagCount(); i++) {
            final NBTTagCompound tag = list.getCompoundTagAt(i);
            final char material = (char) tag.getByte("material");
            if ("DEXYZ".indexOf(material) < 0) continue;
            blocks.add(new RingBlock(tag.getInteger("x"), tag.getInteger("y"), tag.getInteger("z"), material));
        }
    }

    @Override
    public void onUnload() {
        disconnectAllModules();
        super.onUnload();
    }

    @Override
    public void setItemNBT(NBTTagCompound nbt) {
        super.setItemNBT(nbt);
        nbt.setBoolean("AICRingRotation", ringRotationEnabled);
    }

    @Override
    public void onRemoval() {
        disconnectAllModules();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide() && base.getWorld() != null) {
            if (rendererActive || !storedRingBlocks.isEmpty()) deactivateRenderer();
            restorePendingRingBlocks();
            // Occupied/unloaded cells cannot be restored. Return their materials at the controller.
            final int[] counts = new int[5];
            for (RingBlock cell : pendingRingBlocks) counts["DEXYZ".indexOf(cell.material)]++;
            for (int i = 0; i < counts.length; i++) {
                final RingBlock material = new RingBlock(0, 0, 0, "DEXYZ".charAt(i));
                while (counts[i] > 0) {
                    final int amount = Math.min(64, counts[i]);
                    if (!base.getWorld()
                        .spawnEntityInWorld(
                            new EntityItem(
                                base.getWorld(),
                                base.getXCoord() + 0.5,
                                base.getYCoord() + 0.5,
                                base.getZCoord() + 0.5,
                                new ItemStack(material.block(), amount, material.meta()))))
                        break;
                    counts[i] -= amount;
                }
            }
            pendingRingBlocks.clear();
        }
        super.onRemoval();
    }

    // region Placeholder logic (to be replaced by the AIC processing implementation)

    /** TODO: 换成集成工业系统自己的配方池（多配方类型 / 模块分发）。 */
    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.assemblerRecipes;
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return false;
    }

    @Override
    protected float getSpeedBonus() {
        return 1;
    }

    @Override
    public int getMaxParallelRecipes() {
        // TODO: 16 个制造舱 + 三道环的并行公式。
        return 64;
    }

    // endregion

    // region Tooltip / textures

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal("machine.aic.machinetype"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.aic.tooltip.0"))
            .addInfo(StatCollector.translateToLocal("machine.aic.tooltip.1"))
            .addInfo(StatCollector.translateToLocal("machine.aic.tooltip.2"))
            .addInfo(StatCollector.translateToLocal("machine.aic.tooltip.3"))
            .addInfo(StatCollector.translateToLocal("machine.aic.tooltip.4"))
            .addStructureInfo(EnumChatFormatting.YELLOW + StatCollector.translateToLocal("machine.aic.structure"))
            .toolTipFinisher();
        return tt;
    }

    /** 神锻控制器底板：MTEForgeOfGods 用 TEXTURE_INDEX(960) + 1 = 961。 */
    private static final int FOG_CONTROLLER_TEXTURE_INDEX = 961;
    private static IIconContainer SpaceElevatorScreenON;
    private static IIconContainer SpaceElevatorScreenOFF;

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister aBlockIconRegister) {
        // 太空电梯（TTMultiblockBase.ScreenON/ScreenOFF）用的同一组 overlay。
        SpaceElevatorScreenON = Textures.BlockIcons
            .custom(Mods.GregTech.resourceDomain, "iconsets/EM_CONTROLLER_ACTIVE");
        SpaceElevatorScreenOFF = Textures.BlockIcons.custom(Mods.GregTech.resourceDomain, "iconsets/EM_CONTROLLER");
        super.registerIcons(aBlockIconRegister);
    }

    /**
     * 控制器贴图：底板用神锻控制器（961），正面 overlay 换成太空电梯的 EM_CONTROLLER /
     * EM_CONTROLLER_ACTIVE（与 {@code MTSpaceElevator#getTexture}、{@code TTMultiblockBase} 的 ScreenON/OFF 相同）。
     */
    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        final ITexture base = Textures.BlockIcons.getCasingTextureForId(FOG_CONTROLLER_TEXTURE_INDEX);
        if (side == facing) {
            return new ITexture[] { base,
                new TTRenderedExtendedFacingTexture(aActive ? SpaceElevatorScreenON : SpaceElevatorScreenOFF) };
        }
        return new ITexture[] { base };
    }

    // endregion
}
