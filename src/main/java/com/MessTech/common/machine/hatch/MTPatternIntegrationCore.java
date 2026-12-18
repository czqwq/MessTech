package com.MessTech.common.machine.hatch;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.pattern.MachinePatternMapping;
import com.MessTech.common.pattern.MachinePatternMetadata;
import com.MessTech.common.pattern.PatternCoreGui;
import com.MessTech.common.pattern.PatternLink;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.storage.data.IAEStackType;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IInterfaceViewable;
import appeng.container.implementations.ContainerInterfaceTerminal;
import appeng.helpers.DualityInterface;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import gregtech.api.interfaces.IMEConnectable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

/** Query-only provider: AE receives each eligible input hatch as a medium, never this core. */
@gregtech.api.interfaces.metatileentity.IMetaTileEntity.SkipGenerateName
@gregtech.api.interfaces.metatileentity.IMetaTileEntity.SkipGenerateDescription
public class MTPatternIntegrationCore extends MTEHatchInputBus
    implements ICraftingProvider, IGridProxyable, IMEConnectable, IInterfaceViewable {

    private static gregtech.api.interfaces.IIconContainer overlay;

    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister register) {
        overlay = gregtech.api.enums.Textures.BlockIcons.custom("messtech", "pattern/pattern_core");
        super.registerIcons(register);
    }

    @Override
    public ITexture[] getTexturesActive(ITexture casing) {
        return getTexturesInactive(casing);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture casing) {
        return new ITexture[] { casing, gregtech.api.render.TextureFactory.of(overlay) };
    }

    public static final int PAGE_SIZE = 120;
    public static final int PAGES = 8;
    public static final int SLOTS = PAGE_SIZE * PAGES;
    public static final String NAME_KEY = "machine.pattern.core.name";
    private static final int TERMINAL_WIDTH = DualityInterface.NUMBER_OF_PATTERN_SLOTS;
    private static final int MIN_TERMINAL_ROWS = 4;
    private static final int MAX_TERMINAL_ROWS = (SLOTS + TERMINAL_WIDTH - 1) / TERMINAL_WIDTH;
    private final Map<ContainerInterfaceTerminal, TerminalView> terminals = new WeakHashMap<>();

    private static final class TerminalView {

        private int slots;
        private final BitSet changes = new BitSet();
    }

    private UUID identity = UUID.randomUUID();
    private final List<PatternLink> bindings = new ArrayList<>();
    private final Map<ICraftingPatternDetails, String> patterns = new LinkedHashMap<>();
    private boolean inventoryDirty = true;
    private boolean networkDirty = true;
    private boolean allSides;
    private boolean allowOptimization = true;
    private final int[] multipliers = new int[SLOTS];
    {
        java.util.Arrays.fill(multipliers, 1);
    }
    private AENetworkProxy proxy;
    private String lastTopology = "";

    public MTPatternIntegrationCore(int id, String name, String local) {
        super(id, name, local, 6, SLOTS, new String[0]);
        disableSort = true;
        disableFilter = true;
    }

    public MTPatternIntegrationCore(String name, int tier, String[] desc, ITexture[][][] textures) {
        super(name, tier, SLOTS, desc, textures);
        disableSort = true;
        disableFilter = true;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity base) {
        return new MTPatternIntegrationCore(mName, mTier, mDescriptionArray, mTextures);
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal(NAME_KEY);
    }

    public UUID identity() {
        return identity;
    }

    public void bind(MTMachinePatternInput hatch) {
        PatternLink link = PatternLink.of(hatch.getBaseMetaTileEntity(), hatch.identity());
        bindings.removeIf(old -> old.position.equals(link.position));
        bindings.add(link);
        patternsChanged();
        markDirty();
    }

    public void patternsChanged() {
        networkDirty = true;
    }

    @Override
    public void onContentsChanged(int slot) {
        super.onContentsChanged(slot);
        inventoryDirty = true;
        networkDirty = true;
        if (slot < 0 || slot >= SLOTS || terminals.isEmpty()) return;
        terminals.entrySet()
            .removeIf(entry -> {
                ContainerInterfaceTerminal terminal = entry.getKey();
                if (terminal == null || terminal.getPlayerInv().player.openContainer != terminal) return true;
                BitSet changes = entry.getValue().changes;
                if (changes.isEmpty()) terminal.scheduleUpdate();
                changes.set(slot);
                return false;
            });
    }

    private void readPatterns() {
        if (!inventoryDirty) return;
        patterns.clear();
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemStack stack = mInventory[slot];
            if (stack == null || !MachinePatternMetadata.valid(stack)
                || !(stack.getItem() instanceof ICraftingPatternItem item)) continue;
            int bounded = Math
                .min(multiplier(slot), MachinePatternMapping.limit(stack, getBaseMetaTileEntity().getWorld()));
            if (multipliers[slot] != bounded) {
                multipliers[slot] = bounded;
                markDirty();
            }
            ICraftingPatternDetails details = item
                .getPatternForItem(mappedPattern(slot), getBaseMetaTileEntity().getWorld());
            if (details != null && !details.isCraftable() && !details.isInputOnly())
                patterns.put(details, MachinePatternMetadata.recipeMap(stack));
        }
        inventoryDirty = false;
    }

    public boolean contains(ICraftingPatternDetails details) {
        readPatterns();
        return patterns.containsKey(details);
    }

    public int multiplier(int slot) {
        return Math.max(1, multipliers[slot]);
    }

    public void setMultiplier(int slot, int value) {
        int limit = mInventory[slot] == null ? Integer.MAX_VALUE
            : MachinePatternMapping.limit(mInventory[slot], getBaseMetaTileEntity().getWorld());
        int bounded = Math.max(1, Math.min(value, limit));
        if (bounded == multipliers[slot]) return;
        applyMultiplier(slot, bounded);
    }

    private void applyMultiplier(int slot, int bounded) {
        multipliers[slot] = bounded;
        inventoryDirty = true;
        patternsChanged();
        markDirty();
    }

    public void scaleFromTerminal(EntityPlayer player, int slot, boolean divide) {
        if (slot < 0 || slot >= SLOTS || mInventory[slot] == null) return;
        int limit = MachinePatternMapping.limit(mInventory[slot], getBaseMetaTileEntity().getWorld());
        int current = Math.min(multiplier(slot), limit);
        int next = current;
        if (divide && current % 2 == 0) next = current / 2;
        if (!divide && current <= limit / 2) next = current * 2;
        if (next != multiplier(slot)) applyMultiplier(slot, next);
        player.addChatMessage(new ChatComponentTranslation("machine.pattern.mapping.current", next));
    }

    public void mapAll(int value, boolean multiply) {
        for (int slot = 0; slot < SLOTS; slot++) {
            long next = multiply ? (long) multiplier(slot) * Math.max(1, value) : value;
            setMultiplier(slot, (int) Math.min(Integer.MAX_VALUE, next));
        }
    }

    public ItemStack mappedPattern(int slot) {
        return MachinePatternMapping.mapped(mInventory[slot], multiplier(slot), getBaseMetaTileEntity().getWorld());
    }

    @Override
    public boolean allowsPatternOptimization() {
        return allowOptimization;
    }

    public void setAllowsPatternOptimization(boolean allow) {
        allowOptimization = allow;
        markDirty();
    }

    /** Only the optimizer gets this view. Interface terminals continue to operate on physical patterns. */
    public IInventory optimizationInventory() {
        return new InventoryBasic("MessTechPatternMapping", false, SLOTS) {

            @Override
            public ItemStack getStackInSlot(int slot) {
                return mappedPattern(slot);
            }

            @Override
            public void setInventorySlotContents(int slot, ItemStack optimized) {
                if (!allowOptimization) return;
                int next = MachinePatternMapping
                    .optimizedMultiplier(mInventory[slot], optimized, getBaseMetaTileEntity().getWorld());
                if (next > 0) setMultiplier(slot, next);
            }
        };
    }

    private List<MTMachinePatternInput> targets() {
        List<MTMachinePatternInput> result = new ArrayList<>();
        for (PatternLink link : bindings) {
            Object target = link.resolve();
            if (target instanceof MTMachinePatternInput hatch
                && link.matches(hatch.getBaseMetaTileEntity(), hatch.identity())
                && hatch.core() == this) result.add(hatch);
        }
        return result;
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper helper) {
        if (!isActive()) return;
        readPatterns();
        for (var hatch : targets()) for (var details : patterns.keySet()) {
            if (hatch.accepts(details, this)) helper.addCraftingOption(hatch.medium(), details);
        }
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        return false;
    }

    @Override
    public boolean isBusy() {
        return true;
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (!base.isServerSide() || tick % 20 != 0) return;
        // Preserve unloaded addresses, discard only loaded mismatches/replaced instances.
        boolean removed = bindings.removeIf(link -> {
            Object target = link.resolve();
            var failure = WirelessBeamlineUtil.resolveFailure(link.position);
            if (failure == WirelessBeamlineUtil.LinkState.MISSING || (failure == null && target == null)) return true;
            return target != null && (!(target instanceof MTMachinePatternInput hatch)
                || !link.matches(hatch.getBaseMetaTileEntity(), hatch.identity())
                || hatch.core() != this);
        });
        if (removed) {
            markDirty();
            networkDirty = true;
        }
        StringBuilder state = new StringBuilder().append(isActive());
        for (var hatch : targets()) {
            var map = hatch.currentMap();
            state.append(hatch.identity())
                .append(':')
                .append(map == null ? "" : map.unlocalizedName)
                .append(':')
                .append(hatch.configuredCircuit())
                .append(':')
                .append(hatch.isActive())
                .append(':')
                .append(
                    hatch.getBaseMetaTileEntity()
                        .isAllowedToWork());
            try {
                state.append(
                    hatch.getProxy()
                        .getGrid() == getProxy().getGrid());
            } catch (GridAccessException offline) {
                state.append(false);
            }
        }
        String topology = state.toString();
        if (!topology.equals(lastTopology)) {
            lastTopology = topology;
            networkDirty = true;
        }
        if (networkDirty && getProxy().isReady()) try {
            getProxy().getGrid()
                .postEvent(new MENetworkCraftingPatternChange(this, getProxy().getNode()));
            networkDirty = false;
        } catch (GridAccessException offline) {}
        base.setActive(isActive());
    }

    @Override
    public AENetworkProxy getProxy() {
        if (proxy == null) {
            proxy = new AENetworkProxy(this, "proxy", getStackForm(1), true);
            proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
            updateSides();
        }
        return proxy;
    }

    private void updateSides() {
        if (proxy != null && getBaseMetaTileEntity() != null) proxy.setValidSides(
            allSides ? EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN))
                : EnumSet.of(getBaseMetaTileEntity().getFrontFacing()));
    }

    @Override
    public void onFirstTick(IGregTechTileEntity base) {
        super.onFirstTick(base);
        getProxy().onReady();
        updateSides();
    }

    @Override
    public void onFacingChange() {
        updateSides();
    }

    @Override
    public boolean connectsToAllSides() {
        return allSides;
    }

    @Override
    public void setConnectsToAllSides(boolean all) {
        allSides = all;
        updateSides();
        markDirty();
    }

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrench, EntityPlayer player, float x,
        float y, float z, ItemStack tool) {
        if (getBaseMetaTileEntity().isServerSide()) {
            setConnectsToAllSides(!allSides);
            PatternLink.message(player, "GT5U.hatch.additionalConnection." + allSides);
        }
        return true;
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection side) {
        return allSides || isOutputFacing(side) ? AECableType.SMART : AECableType.NONE;
    }

    @Override
    public IGridNode getGridNode(ForgeDirection side) {
        return getProxy().getNode();
    }

    @Override
    public DimensionalCoord getLocation() {
        var base = getBaseMetaTileEntity();
        return new DimensionalCoord(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    @Override
    public void gridChanged() {
        patternsChanged();
    }

    @Override
    public void securityBreak() {}

    public boolean isActive() {
        return getProxy().isActive() && getBaseMetaTileEntity().isAllowedToWork();
    }

    @Override
    public int getCircuitSlot() {
        return -1;
    }

    @Override
    public boolean allowSelectCircuit() {
        return false;
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return slot >= 0 && slot < SLOTS && stack != null && stack.getItem() instanceof ICraftingPatternItem;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity base, int slot, ForgeDirection side, ItemStack stack) {
        return isItemValidForSlot(slot, stack);
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity base, int slot, ForgeDirection side, ItemStack stack) {
        return true;
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer player, float x, float y, float z,
        ItemStack tool) {}

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        return new PatternCoreGui(this).build(data, sync, settings);
    }

    @Override
    public void onLeftclick(IGregTechTileEntity base, EntityPlayer player) {
        ItemStack stick = player.getHeldItem();
        if (!base.isServerSide() || !PatternLink.stick(stick)) return;
        if (!stick.hasTagCompound()) stick.setTagCompound(new NBTTagCompound());
        stick.stackTagCompound.setTag(
            "MessTechPatternCore",
            PatternLink.of(base, identity)
                .save());
        PatternLink.message(player, "machine.pattern.link.saved");
    }

    @Override
    public String[] getDescription() {
        return new String[] { StatCollector.translateToLocal("machine.pattern.core.desc.0"),
            StatCollector.translateToLocal("machine.pattern.core.desc.1"),
            StatCollector.translateToLocal("machine.pattern.core.desc.2"),
            StatCollector.translateToLocal("machine.pattern.core.desc.3") };
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setString("mtIdentity", identity.toString());
        tag.setBoolean("mtAllSides", allSides);
        tag.setBoolean("mtAllowOptimization", allowOptimization);
        tag.setIntArray("mtPatternMultipliers", multipliers);
        NBTTagList list = new NBTTagList();
        for (var link : bindings) list.appendTag(link.save());
        tag.setTag("mtBindings", list);
        if (proxy != null) proxy.writeToNBT(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        try {
            identity = UUID.fromString(tag.getString("mtIdentity"));
        } catch (IllegalArgumentException ignored) {}
        allSides = tag.getBoolean("mtAllSides");
        allowOptimization = !tag.hasKey("mtAllowOptimization") || tag.getBoolean("mtAllowOptimization");
        int[] savedMultipliers = tag.getIntArray("mtPatternMultipliers");
        for (int i = 0; i < SLOTS; i++)
            multipliers[i] = i < savedMultipliers.length ? Math.max(1, savedMultipliers[i]) : 1;
        bindings.clear();
        var list = tag.getTagList("mtBindings", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            var link = PatternLink.load(list.getCompoundTagAt(i));
            if (link != null) bindings.add(link);
        }
        getProxy().readFromNBT(tag);
        inventoryDirty = true;
        networkDirty = true;
    }

    /** AE already sends all contents on first open and on resize. Other changes need per-viewer deltas. */
    public int[] collectTerminalChanges(ContainerInterfaceTerminal terminal, int slots) {
        TerminalView view = terminals.computeIfAbsent(terminal, ignored -> new TerminalView());
        if (view.slots != slots) {
            view.slots = slots;
            view.changes.clear();
        }
        if (view.changes.isEmpty()) return null;
        int[] indices = view.changes.stream()
            .filter(index -> index < slots)
            .toArray();
        view.changes.clear();
        return indices.length == 0 ? null : indices;
    }

    public boolean hasPendingTerminalChange(ContainerInterfaceTerminal terminal, int slot, boolean bulk) {
        TerminalView view = terminals.get(terminal);
        return view == null || (bulk ? !view.changes.isEmpty() : view.changes.get(slot));
    }

    @Override
    public int rows() {
        // A pattern placed on a later page of the core must remain reachable even across empty rows.
        for (int slot = SLOTS - 1; slot >= (MIN_TERMINAL_ROWS - 1) * TERMINAL_WIDTH; slot--) {
            if (mInventory[slot] != null) return Math.min(MAX_TERMINAL_ROWS, slot / TERMINAL_WIDTH + 2);
        }
        return MIN_TERMINAL_ROWS;
    }

    @Override
    public int rowSize() {
        return TERMINAL_WIDTH;
    }

    @Override
    public int numSlots() {
        return Math.min(SLOTS, rows() * TERMINAL_WIDTH);
    }

    @Override
    public IInventory getPatterns() {
        return (IInventory) getBaseMetaTileEntity();
    }

    @Override
    public String getName() {
        return getLocalName();
    }

    @Override
    public String getRawName() {
        return NAME_KEY;
    }

    @Override
    public TileEntity getTileEntity() {
        return (TileEntity) getBaseMetaTileEntity();
    }

    @Override
    public boolean shouldDisplay() {
        return true;
    }

    @Override
    public ItemStack getSelfRep() {
        return getStackForm(1);
    }

    @Override
    public IAEStackType<?>[] getSupportedStackTypes() {
        return new IAEStackType<?>[] { appeng.util.item.AEItemStackType.ITEM_STACK_TYPE,
            appeng.util.item.AEFluidStackType.FLUID_STACK_TYPE };
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        tag.setInteger("mtBindings", bindings.size());
        tag.setBoolean("mtActive", isActive());
        tag.setBoolean("mtPowered", getProxy().isPowered());
        int invalid = 0;
        for (var stack : mInventory) if (stack != null && !MachinePatternMetadata.valid(stack)) invalid++;
        tag.setInteger("mtInvalid", invalid);
        tag.setInteger(
            "mtStuck",
            targets().stream()
                .mapToInt(hatch -> hatch.stuckBuffers())
                .sum());
        readPatterns();
        var list = new NBTTagList();
        new LinkedHashSet<>(patterns.values()).forEach(map -> list.appendTag(new NBTTagString(map)));
        tag.setTag("mtMaps", list);
    }

    @Override
    public void getWailaBody(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        var tag = accessor.getNBTData();
        lines.add(StatCollector.translateToLocalFormatted("machine.pattern.waila.slots", SLOTS));
        lines.add(
            StatCollector.translateToLocalFormatted("machine.pattern.waila.bindings", tag.getInteger("mtBindings")));
        lines.add(
            StatCollector.translateToLocalFormatted(
                "machine.pattern.waila.node",
                StatCollector.translateToLocal(
                    tag.getBoolean("mtActive") ? "machine.pattern.online" : "machine.pattern.offline"),
                StatCollector.translateToLocal(
                    tag.getBoolean("mtPowered") ? "machine.pattern.powered" : "machine.pattern.unpowered")));
        var maps = tag.getTagList("mtMaps", 8);
        List<String> names = new ArrayList<>();
        for (int i = 0; i < maps.tagCount(); i++) names.add(StatCollector.translateToLocal(maps.getStringTagAt(i)));
        lines.add(StatCollector.translateToLocalFormatted("machine.pattern.waila.map", String.join(" / ", names)));
        lines.add(
            StatCollector.translateToLocalFormatted(
                "machine.pattern.waila.errors",
                tag.getInteger("mtInvalid"),
                tag.getInteger("mtStuck")));
    }
}
