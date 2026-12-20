package com.MessTech.common.machine.hatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.pattern.MachinePatternMedium;
import com.MessTech.common.pattern.MachinePatternMetadata;
import com.MessTech.common.pattern.PatternLink;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.container.ContainerNull;
import appeng.me.GridAccessException;
import appeng.util.inv.MEInventoryCrafting;
import appeng.util.inv.WrapperInventoryRange;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.IHatchWatcher;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

/** Native GT input category/UI; integrated inputs also use native per-pattern buffers. */
@gregtech.api.interfaces.metatileentity.IMetaTileEntity.SkipGenerateName
@gregtech.api.interfaces.metatileentity.IMetaTileEntity.SkipGenerateDescription
public class MTMachinePatternInput extends MTEHatchCraftingInputME implements MachinePatternMedium.Bulk {

    private static gregtech.api.interfaces.IIconContainer overlay;
    private static gregtech.api.interfaces.IIconContainer busOverlay;
    private static final ThreadLocal<MTMachinePatternInput> WAILA_SOURCE = new ThreadLocal<>();

    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister register) {
        overlay = gregtech.api.enums.Textures.BlockIcons.custom("messtech", "pattern/pattern_input_assembly");
        busOverlay = gregtech.api.enums.Textures.BlockIcons.custom("messtech", "pattern/pattern_input_bus");
        super.registerIcons(register);
    }

    @Override
    public ITexture[] getTexturesActive(ITexture casing) {
        return getTexturesInactive(casing);
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture casing) {
        return new ITexture[] { casing,
            gregtech.api.render.TextureFactory.of(supportsFluids() ? overlay : busOverlay) };
    }

    private UUID identity = UUID.randomUUID();
    private PatternLink coreLink;
    private final Map<ICraftingPatternDetails, PatternSlot<MTEHatchCraftingInputME>> remote = new LinkedHashMap<>();
    private ICraftingMedium medium;
    private String previousState = "";

    public MTMachinePatternInput(int id, String name, String local, boolean fluids) {
        super(id, name, local, fluids);
    }

    public MTMachinePatternInput(String name, int tier, String[] desc, ITexture[][][] textures, boolean fluids) {
        super(name, tier, desc, textures, fluids);
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity base) {
        return new MTMachinePatternInput(mName, mTier, mDescriptionArray, mTextures, supportsFluids());
    }

    public int stuckBuffers() {
        int count = 0;
        RecipeMap<?> map = currentMap();
        for (var entry : remote.entrySet()) {
            if (!entry.getValue()
                .isEmpty() && !matchesSelection(entry.getKey(), map)) count++;
        }
        return count;
    }

    @Override
    public String getLocalName() {
        return StatCollector.translateToLocal(
            supportsFluids() ? "machine.pattern.input.assembly.name" : "machine.pattern.input.bus.name");
    }

    public PatternLink link() {
        return coreLink;
    }

    public String coreCoordinates() {
        return coreLink == null ? "" : coreLink.coordinates();
    }

    public String connectionStatus() {
        if (coreLink == null) return "machine.pattern.connection.unbound";
        MTPatternIntegrationCore core = core();
        if (core == null) return "machine.pattern.connection.unavailable";
        try {
            return core.isActive() && isActive()
                && getProxy().getGrid() == core.getProxy()
                    .getGrid() ? "machine.pattern.connection.connected" : "machine.pattern.connection.offline";
        } catch (GridAccessException offline) {
            return "machine.pattern.connection.offline";
        }
    }

    @Override
    public com.cleanroommc.modularui.screen.ModularPanel buildUI(com.cleanroommc.modularui.factory.PosGuiData data,
        com.cleanroommc.modularui.value.sync.PanelSyncManager sync,
        com.cleanroommc.modularui.screen.UISettings settings) {
        return new com.MessTech.common.pattern.MachinePatternInputGui(this).build(data, sync, settings);
    }

    public UUID identity() {
        return identity;
    }

    public MTPatternIntegrationCore core() {
        Object target = coreLink == null ? null : coreLink.resolve();
        return target instanceof MTPatternIntegrationCore core
            && coreLink.matches(core.getBaseMetaTileEntity(), core.identity()) ? core : null;
    }

    public RecipeMap<?> currentMap() {
        for (IHatchWatcher watcher : watchers) {
            if (watcher instanceof MTEMultiBlockBase machine && machine.mMachine
                && machine.mDualInputHatches.contains(this)
                && machine.getBaseMetaTileEntity() != null
                && !machine.getBaseMetaTileEntity()
                    .isDead()) {
                return machine instanceof MachinePatternMetadata.PoolSelector selector
                    ? selector.getPatternRecipeMap(configuredCircuit())
                    : machine.getRecipeMap();
            }
        }
        return null;
    }

    public boolean accepts(ICraftingPatternDetails details, MTPatternIntegrationCore core) {
        if (core == null || core() != core
            || !isActive()
            || !getBaseMetaTileEntity().isAllowedToWork()
            || !core.isActive()) return false;
        if (!matchesSelection(details, currentMap()) || !supportsInputs(details)) return false;
        try {
            if (getProxy().getGrid() != core.getProxy()
                .getGrid()) return false;
        } catch (GridAccessException offline) {
            return false;
        }
        return !details.isCraftable() && !details.isInputOnly();
    }

    public ICraftingMedium medium() {
        if (medium == null) medium = MachinePatternMedium.create(this);
        return medium;
    }

    public int configuredCircuit() {
        return MachinePatternMetadata.ghostCircuit(getStackInSlot(getCircuitSlot()));
    }

    @Override
    public IInventory getPatterns() {
        // AE's MOVE_REGION and optimizer traverse the entire returned inventory, including any non-pattern slots.
        return new WrapperInventoryRange(this, 0, numSlots(), false);
    }

    private boolean matchesSelection(ICraftingPatternDetails details, RecipeMap<?> map) {
        ItemStack pattern = details.getPattern();
        return map != null && map.unlocalizedName.equals(MachinePatternMetadata.recipeMap(pattern))
            && MachinePatternMetadata.circuitMatches(pattern, getStackInSlot(getCircuitSlot()));
    }

    private boolean matchesLocalSelection(ICraftingPatternDetails details, RecipeMap<?> map) {
        return details != null
            && (!MachinePatternMetadata.valid(details.getPattern()) || matchesSelection(details, map));
    }

    private boolean supportsInput(IAEStack<?> stack) {
        return stack == null || stack instanceof IAEItemStack || (supportsFluids() && stack instanceof IAEFluidStack);
    }

    private boolean supportsInputs(ICraftingPatternDetails details) {
        for (var input : details.getAEInputs()) if (!supportsInput(input)) return false;
        return true;
    }

    @Override
    public void provideCrafting(ICraftingProviderHelper helper) {
        if (!isActive()) return;
        RecipeMap<?> map = currentMap();
        for (int i = 0; i < numSlots(); i++) {
            ItemStack stack = getStackInSlot(i);
            if (stack == null || !(stack.getItem() instanceof ICraftingPatternItem item)) continue;
            var details = item.getPatternForItem(stack, getBaseMetaTileEntity().getWorld());
            // Unmarked local patterns retain native behavior; marked machine patterns must match their selector.
            if (matchesLocalSelection(details, map) && supportsInputs(details))
                helper.addCraftingOption(medium(), details);
        }
    }

    private boolean integrated(ICraftingPatternDetails details) {
        MTPatternIntegrationCore core = core();
        return core != null && accepts(details, core) && core.contains(details);
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!isActive() || !getBaseMetaTileEntity().isAllowedToWork()) return false;
        if (!matchesLocalSelection(details, currentMap()) || !supportsInputs(details)) return false;
        PatternSlot<MTEHatchCraftingInputME> buffer = null;
        if (!integrated(details)) {
            var slots = super.inventories();
            while (slots.hasNext()) {
                var slot = slots.next();
                if (details.equals(slot.getPatternDetails())) {
                    buffer = slot;
                    break;
                }
            }
            if (buffer == null) return false;
        }
        if (!(table instanceof MEInventoryCrafting me)) return false;
        for (int i = 0; i < me.getSizeInventory(); i++) {
            if (!supportsInput(me.getAEStackInSlot(i))) return false;
        }
        if (buffer == null) buffer = remote.computeIfAbsent(
            details,
            key -> new PatternSlot<>(
                key.getPattern()
                    .copy(),
                this));
        // Native insertion mutates quantities while splitting int stacks; hand it copies only.
        MEInventoryCrafting copy = new MEInventoryCrafting(new ContainerNull(), Math.max(1, me.getSizeInventory()), 1);
        for (int i = 0; i < me.getSizeInventory(); i++) {
            var stack = me.getAEStackInSlot(i);
            if (stack != null) copy.setInventorySlotContents(i, stack.copy());
        }
        buffer.insertItemsAndFluids(copy);
        markDirty();
        notifyWatchers();
        for (var slave : getProxyHatches()) slave.onParentInvChange();
        return true;
    }

    public int[] pushPatternMulti(ICraftingPatternDetails details, InventoryCrafting table, int maximum) {
        if (disablePatternOptimization || maximum <= 0
            || details.isCraftable()
            || !(table instanceof MEInventoryCrafting me)) return new int[] { 0 };
        int count = maximum;
        for (int i = 0; i < me.getSizeInventory(); i++) {
            var stack = me.getAEStackInSlot(i);
            if (stack != null && stack.getStackSize() > 0)
                // One int-sized chunk per material per call; native buffers may hold more than one chunk.
                count = (int) Math.min(count, Math.max(1, Integer.MAX_VALUE / stack.getStackSize()));
        }
        for (var output : details.getCondensedAEOutputs()) if (output != null && output.getStackSize() > 0)
            count = (int) Math.min(count, Long.MAX_VALUE / output.getStackSize());
        if (count <= 0) return new int[] { 0 };
        MEInventoryCrafting batch = new MEInventoryCrafting(new ContainerNull(), Math.max(1, me.getSizeInventory()), 1);
        for (int i = 0; i < me.getSizeInventory(); i++) {
            var stack = me.getAEStackInSlot(i);
            if (stack != null) batch.setInventorySlotContents(
                i,
                stack.copy()
                    .setStackSize(stack.getStackSize() * count));
        }
        return new int[] { pushPattern(details, batch) ? count : 0 };
    }

    @Override
    public Iterator<PatternSlot<MTEHatchCraftingInputME>> inventories() {
        List<PatternSlot<MTEHatchCraftingInputME>> all = new ArrayList<>();
        // GT reads the live shared circuit when it first tries a buffer. A queued job may outlive that selection.
        // Do not require the core to stay online once the ingredients have been delivered.
        boolean collectingWaila = WAILA_SOURCE.get() == this;
        RecipeMap<?> map = currentMap();
        super.inventories().forEachRemaining(
            slot -> { if (collectingWaila || matchesLocalSelection(slot.getPatternDetails(), map)) all.add(slot); });
        remote.forEach((details, slot) -> { if (collectingWaila || matchesSelection(details, map)) all.add(slot); });
        return all.iterator();
    }

    @Override
    public Iterator<PatternSlot<MTEHatchCraftingInputME>> inventoriesReversed() {
        List<PatternSlot<MTEHatchCraftingInputME>> all = new ArrayList<>();
        inventories().forEachRemaining(all::add);
        Collections.reverse(all);
        return all.iterator();
    }

    @Override
    public void onContentsChanged(int slot) {
        super.onContentsChanged(slot);
        if (slot >= 0 && slot < numSlots() && getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isServerSide())
            onPatternChange(slot, getStackInSlot(slot));
    }

    @Override
    public Optional<IDualInputInventory> getFirstNonEmptyInventory() {
        var it = inventories();
        while (it.hasNext()) {
            var slot = it.next();
            if (!slot.isEmpty()) return Optional.of(slot);
        }
        return Optional.empty();
    }

    @Override
    public void refundAll(boolean drop) {
        super.refundAll(drop);
        for (var buffer : remote.values()) try {
            buffer.refund(getProxy(), new MachineSource((IActionHost) getBaseMetaTileEntity()), drop);
        } catch (GridAccessException offline) {}
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (!base.isServerSide() || tick % 20 != 0) return;
        if (remote.entrySet()
            .removeIf(
                entry -> entry.getValue()
                    .isEmpty() && (core() == null || !core().contains(entry.getKey()))))
            markDirty();
        var map = currentMap();
        String state = (map == null ? "" : map.unlocalizedName) + ":"
            + isActive()
            + ":"
            + base.isAllowedToWork()
            + ":"
            + configuredCircuit();
        if (!state.equals(previousState)) {
            previousState = state;
            notifyWatchers();
            for (var slave : getProxyHatches()) slave.onParentInvChange();
            MTPatternIntegrationCore core = core();
            if (core != null) core.patternsChanged();
            try {
                getProxy().getGrid()
                    .postEvent(
                        new appeng.api.networking.events.MENetworkCraftingPatternChange(this, getProxy().getNode()));
            } catch (GridAccessException offline) {}
        }
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity base, EntityPlayer player, ForgeDirection side, float x, float y,
        float z) {
        ItemStack stick = player.getHeldItem();
        if (PatternLink.stick(stick) && stick.hasTagCompound()
            && stick.stackTagCompound.hasKey("MessTechPatternCore")) {
            if (base.isServerSide()) {
                PatternLink link = PatternLink.load(stick.stackTagCompound.getCompoundTag("MessTechPatternCore"));
                Object target = link == null ? null : link.resolve();
                if (target instanceof MTPatternIntegrationCore core
                    && link.matches(core.getBaseMetaTileEntity(), core.identity())) {
                    var old = core();
                    coreLink = link;
                    core.bind(this);
                    if (old != null) old.patternsChanged();
                    markDirty();
                    PatternLink.message(player, "machine.pattern.link.bound");
                } else PatternLink.message(player, "machine.pattern.link.invalid");
            }
            return true;
        }
        return super.onRightclick(base, player, side, x, y, z);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setString("MessTechPatternIdentity", identity.toString());
        if (coreLink != null) tag.setTag("MessTechPatternCore", coreLink.save());
        NBTTagList list = new NBTTagList();
        for (var buffer : remote.values()) list.appendTag(buffer.writeToNBT(new NBTTagCompound()));
        tag.setTag("MessTechRemoteBuffers", list);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        try {
            identity = UUID.fromString(tag.getString("MessTechPatternIdentity"));
        } catch (IllegalArgumentException ignored) {}
        coreLink = PatternLink.load(tag.getCompoundTag("MessTechPatternCore"));
        remote.clear();
        NBTTagList list = tag.getTagList("MessTechRemoteBuffers", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            var entry = list.getCompoundTagAt(i);
            ItemStack pattern = ItemStack.loadItemStackFromNBT(entry.getCompoundTag("pattern"));
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            var buffer = new PatternSlot<MTEHatchCraftingInputME>(pattern, entry, this);
            if (buffer.getPatternDetails() != null) remote.put(buffer.getPatternDetails(), buffer);
        }
    }

    @Override
    public String[] getDescription() {
        var lines = new ArrayList<>(Arrays.asList(super.getDescription()));
        lines.add(StatCollector.translateToLocal("machine.pattern.input.desc"));
        lines.add(StatCollector.translateToLocal("machine.pattern.input.bind"));
        return lines.toArray(new String[0]);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        // The native Waila summary also walks inventories(). Include paused buffers in the stock count.
        WAILA_SOURCE.set(this);
        try {
            super.getWailaNBTData(player, tile, tag, world, x, y, z);
        } finally {
            WAILA_SOURCE.remove();
        }
        tag.setString("mtCore", coreLink == null ? "" : coreLink.coordinates());
        var map = currentMap();
        tag.setString("mtMap", map == null ? "" : map.unlocalizedName);
        tag.setString("mtStatus", connectionStatus());
        if (coreLink != null) {
            NBTTagCompound preview = new NBTTagCompound();
            preview.setInteger("dim", coreLink.position.dimension);
            preview.setInteger("x", coreLink.position.x);
            preview.setInteger("y", coreLink.position.y);
            preview.setInteger("z", coreLink.position.z);
            preview.setInteger("sx", x);
            preview.setInteger("sy", y);
            preview.setInteger("sz", z);
            if (coreLink.position.dimension == world.provider.dimensionId) tag.setTag("mtPatternPreview", preview);
        }
    }

    @Override
    public void getWailaBody(ItemStack stack, List<String> lines, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(stack, lines, accessor, config);
        var tag = accessor.getNBTData();
        if (tag.hasKey("mtPatternPreview"))
            com.MessTech.init.MessTech.proxy.previewMachineLink(tag.getCompoundTag("mtPatternPreview"));
        lines.add(StatCollector.translateToLocal(tag.getString("mtStatus")));
        lines.add(StatCollector.translateToLocalFormatted("machine.pattern.waila.core", tag.getString("mtCore")));
        String map = tag.getString("mtMap");
        lines.add(
            StatCollector.translateToLocalFormatted(
                "machine.pattern.waila.map",
                map.isEmpty() ? StatCollector.translateToLocal("machine.pattern.none")
                    : StatCollector.translateToLocal(map)));
    }
}
