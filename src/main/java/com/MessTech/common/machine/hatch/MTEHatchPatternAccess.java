package com.MessTech.common.machine.hatch;

import static net.minecraft.util.StatCollector.translateToLocal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.machine.MTSmallMolecularArcaneAssembler;
import com.MessTech.common.pattern.ArcaneRefundData;
import com.MessTech.common.recipe.MTArcaneAssemblyRecipes;
import com.MessTech.common.recipe.MTArcaneAssemblyRecipes.PatternMatch;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkBootingStatusChange;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.items.misc.ItemEncodedPattern;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.util.inv.MEInventoryCrafting;
import appeng.util.item.AEItemStack;
import gregtech.api.casing.Casings;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility.ItemId;

/**
 * Pattern access hatch (样板访问仓) of the Small Molecular Arcane Assembler: an AE2 crafting medium that stores encoded
 * patterns for the machine's arcane recipes.
 *
 * <p>
 * The hatch is the machine's AE network node (the controller itself has no grid proxy), so AE cables connect directly
 * to it. It reads the pattern's condensed inputs/outputs, checks them against the machine's recipe pool and registers
 * the pattern with the network; the AE crafting CPU then extracts the ingredients and pushes the pattern into the
 * hatch, which buffers the delivered materials by pattern and actual ingredient variant. The controller pays the
 * aspects
 * and consumes the materials when it starts a batch, then
 * injects the results (plus non-consumed inputs) back into the ME network through this hatch.
 *
 * <p>
 * The casing is Magic Casing; the front overlay is GT5U's pattern provider overlay (the Large Molecular Assembler's
 * pattern provider hatch icon), as requested.
 */
public class MTEHatchPatternAccess extends MTEHatchInputBus implements ICraftingProvider, IGridProxyable {

    /** EV tier: the machine runs at EV (2048 EU/t) and the hatch tier drives its item form and GUI grid. */
    private static final int TIER = 4;
    /**
     * Pattern slots. Must equal {@code (tier + 1)^2} (GT5U's {@code MTEHatch.getSlots}), because the inherited input
     * bus
     * GUI and slot math derive the slot count from the tier; each slot holds one encoded pattern.
     */
    public static final int SLOT_COUNT = (TIER + 1) * (TIER + 1);

    private static final IIconContainer PATTERN_PROVIDER_OVERLAY = Textures.BlockIcons.OVERLAY_HATCH_PATTERN_PROVIDER;
    private static final String REFUND_KEY = "mtArcaneRefund";
    private static final String TICKET_KEY = "mtArcaneRefundTicket";
    private static final int RETRY_LIMIT = 32;

    /** One operation's exact ingredients, shared by all matching dispatches in this buffer. */
    public record BufferedInputs(ItemId pattern, Map<ItemId, Integer> materials) {

        private static BufferedInputs of(ItemStack pattern, List<ItemStack> unitInputs) {
            Map<ItemId, Integer> materials = new LinkedHashMap<>();
            for (ItemStack stack : unitInputs) {
                materials.merge(ItemId.create(stack), stack.stackSize, Integer::sum);
            }
            return new BufferedInputs(ItemId.create(pattern), Map.copyOf(materials));
        }

        public List<ItemStack> unitInputs() {
            List<ItemStack> stacks = new ArrayList<>(materials.size());
            materials.forEach((item, amount) -> stacks.add(item.getItemStack(amount)));
            return stacks;
        }
    }

    private final Map<BufferedInputs, Long> bufferedInputs = new LinkedHashMap<>();
    private final Map<BufferedInputs, Long> bufferedInputsView = Collections.unmodifiableMap(bufferedInputs);
    private final Map<ICraftingPatternDetails, PatternMatch> advertisedPatterns = new HashMap<>();
    private String pendingRefund = "";
    private String dropTicket = "";
    private boolean redeemTicket;
    @Nullable
    private AENetworkProxy gridProxy;
    @Nullable
    private MTSmallMolecularArcaneAssembler controller;
    private boolean patternsDirty = true;

    public MTEHatchPatternAccess(int aID, String aName, String aNameRegional) {
        super(
            aID,
            aName,
            aNameRegional,
            TIER,
            SLOT_COUNT,
            new String[] { translateToLocal("machine.patternaccesshatch.tooltip.1"),
                translateToLocal("machine.patternaccesshatch.tooltip.2"),
                translateToLocal("machine.patternaccesshatch.tooltip.3"),
                translateToLocal("machine.patternaccesshatch.tooltip.4") });
        this.disableSort = true;
        // The bus recipe-map filter would reject pattern items (the machine's recipe map holds recipes, not patterns).
        this.disableFilter = true;
    }

    public MTEHatchPatternAccess(String aName, int aTier, String[] aDescription, ITexture[][][] aTextures) {
        super(aName, aTier, SLOT_COUNT, aDescription, aTextures);
        this.disableSort = true;
        this.disableFilter = true;
    }

    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchPatternAccess(this.mName, this.mTier, this.mDescriptionArray, this.mTextures);
    }

    /**
     * The inherited input bus description is generic and, worse, derived from the tier's slot count; a pattern hatch
     * must explain its own function instead.
     */
    @Override
    public String[] getDescription() {
        return new String[] { translateToLocal("machine.patternaccesshatch.tooltip.1"),
            translateToLocal("machine.patternaccesshatch.tooltip.2"),
            translateToLocal("machine.patternaccesshatch.tooltip.3"),
            translateToLocal("machine.patternaccesshatch.tooltip.4"),
            translateToLocal("machine.patternaccesshatch.tooltip.5"),
            translateToLocal("machine.patternaccesshatch.tooltip.6") };
    }

    /** Only encoded arcane patterns may enter through pipes/hoppers either; the base bus would accept anything. */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return isItemValidForSlot(aIndex, aStack);
    }

    /**
     * The base bus' screwdriver toggles the recipe-map filter, which would lock patterns out; keep the filter fixed.
     */
    @Override
    public void onScrewdriverRightClick(ForgeDirection side, net.minecraft.entity.player.EntityPlayer aPlayer, float aX,
        float aY, float aZ, ItemStack aTool) {}

    // region inventory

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
    public boolean isItemValidForSlot(int aIndex, ItemStack aStack) {
        if (aStack == null) return true;
        if (!(aStack.getItem() instanceof ItemEncodedPattern)) return false;

        final IGregTechTileEntity base = getBaseMetaTileEntity();
        // The client cannot decode an AE pattern reliably; only the item type is checked there, the server re-validates
        // the pattern against the machine's recipe pool.
        if (base == null || base.getWorld() == null || base.getWorld().isRemote) return true;
        return isValidArcanePattern(aStack, base.getWorld());
    }

    @Nullable
    private World getSafeWorld() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }

    /**
     * @return whether the encoded AE2 pattern describes one or more operations of a recipe in the arcane pool.
     */
    public static boolean isValidArcanePattern(@Nullable ItemStack stack, @Nullable World world) {
        if (world == null) return false;
        final ICraftingPatternDetails details = getPatternDetails(stack, world);
        return details != null && matchPattern(details) != null;
    }

    @Nullable
    private static PatternMatch matchPattern(ICraftingPatternDetails details) {
        PatternMatch pattern = MTArcaneAssemblyRecipes.findRecipeForPattern(
            itemStacks(details.getCondensedAEInputs()),
            itemStacks(details.getCondensedAEOutputs()));
        return pattern != null && (!details.isCraftable() || pattern.operations() == 1) ? pattern : null;
    }

    @Nullable
    public static ICraftingPatternDetails getPatternDetails(@Nullable ItemStack stack, @Nullable World world) {
        if (stack == null || world == null || !(stack.getItem() instanceof ItemEncodedPattern encoded)) return null;
        // Both AE crafting (3x3) patterns and processing patterns are accepted: the arcane pool is a GT recipe map, so
        // pattern terminals encode it as a processing pattern (its recipe is not a vanilla IRecipe).
        return encoded.getPatternForItem(stack, world);
    }

    private static List<IAEItemStack> itemStacks(IAEStack<?>[] stacks) {
        final List<IAEItemStack> result = new ArrayList<>(stacks == null ? 0 : stacks.length);
        if (stacks == null) return result;
        for (IAEStack<?> stack : stacks) {
            if (stack == null) continue;
            if (!(stack instanceof IAEItemStack item) || item.getStackSize() <= 0) return List.of();
            result.add(item);
        }
        return result;
    }
    // endregion

    // region machine binding

    public void bindController(@Nullable MTSmallMolecularArcaneAssembler machine) {
        if (this.controller == machine) return;
        this.controller = machine;
        markPatternsDirty();
    }

    @Nullable
    public MTSmallMolecularArcaneAssembler getController() {
        return controller;
    }

    /** @return whether patterns can currently be offered to the network: bound to a formed machine with a live grid. */
    private boolean isCraftingAvailable() {
        return controller != null && getProxy().isActive();
    }
    // endregion

    // region AE2 crafting provider

    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        advertisedPatterns.clear();
        if (!isCraftingAvailable()) return;
        final World world = getSafeWorld();
        if (world == null) return;

        for (int slot = 0; slot < getSizeInventory(); slot++) {
            final ItemStack stack = getStackInSlot(slot);
            final ICraftingPatternDetails details = getPatternDetails(stack, world);
            if (details == null) continue;
            PatternMatch match = matchPattern(details);
            if (match != null) {
                advertisedPatterns.put(details, match);
                craftingTracker.addCraftingOption(this, details);
            }
        }
    }

    @Override
    public boolean pushPattern(ICraftingPatternDetails patternDetails, InventoryCrafting table) {
        final MTSmallMolecularArcaneAssembler machine = controller;
        if (machine == null || !machine.canAcceptPatternInputs() || !getProxy().isActive()) return false;

        PatternMatch pattern = advertisedPatterns.get(patternDetails);
        if (pattern == null) return false;

        final List<IAEItemStack> provided = new ArrayList<>(table.getSizeInventory());
        for (int slot = 0; slot < table.getSizeInventory(); slot++) {
            final IAEStack<?> stack = table instanceof MEInventoryCrafting crafting ? crafting.getAEStackInSlot(slot)
                : AEItemStack.create(table.getStackInSlot(slot));
            if (stack == null) continue;
            if (!(stack instanceof IAEItemStack item)) return false;
            provided.add(item);
        }

        List<ItemStack> unitInputs = MTArcaneAssemblyRecipes.matchProvidedInputs(pattern, provided);
        if (unitInputs.isEmpty()) return false;
        BufferedInputs buffered = BufferedInputs.of(patternDetails.getPattern(), unitInputs);
        long queued = bufferedInputs.getOrDefault(buffered, 0L);
        int largestInput = unitInputs.stream()
            .mapToInt(stack -> stack.stackSize)
            .max()
            .orElseThrow();
        if (pattern.operations() > Long.MAX_VALUE / largestInput - queued) return false;

        bufferedInputs.put(buffered, queued + pattern.operations());
        markDirty();
        machine.onPatternInputsChanged();
        return true;
    }

    @Override
    public boolean isBusy() {
        final MTSmallMolecularArcaneAssembler machine = controller;
        return machine == null || !machine.canAcceptPatternInputs() || !getProxy().isActive();
    }

    public Map<BufferedInputs, Long> getBufferedInputs() {
        return bufferedInputsView;
    }

    @Nullable
    public PatternMatch resolveBufferedPattern(BufferedInputs buffered) {
        ICraftingPatternDetails details = getPatternDetails(
            buffered.pattern()
                .getItemStack(),
            getSafeWorld());
        if (details == null) return null;
        PatternMatch advertised = advertisedPatterns.get(details);
        return advertised != null ? advertised : matchPattern(details);
    }

    public void takeBufferedInputs(BufferedInputs buffered, long operations) {
        long remaining = bufferedInputs.get(buffered) - operations;
        if (remaining == 0) {
            bufferedInputs.remove(buffered);
        } else {
            bufferedInputs.put(buffered, remaining);
        }
        markDirty();
    }

    /**
     * Injects the finished stacks into this hatch's ME network.
     *
     * @return the stacks the network did not accept (empty when everything went in).
     */
    public List<IAEItemStack> injectIntoNetwork(List<IAEItemStack> stacks) {
        if (stacks.isEmpty()) return stacks;

        final AENetworkProxy proxy = getProxy();
        if (!proxy.isActive()) return stacks;
        final IMEMonitor<IAEItemStack> inventory;
        try {
            inventory = proxy.getStorage()
                .getItemInventory();
        } catch (GridAccessException e) {
            return stacks;
        }

        final List<IAEItemStack> remaining = new ArrayList<>(stacks.size());
        final MachineSource source = new MachineSource((IActionHost) getBaseMetaTileEntity());
        boolean changed = false;
        for (IAEItemStack stack : stacks) {
            final IAEItemStack rest = inventory.injectItems(stack.copy(), Actionable.MODULATE, source);
            long left = rest == null ? 0 : rest.getStackSize();
            if (left > 0) remaining.add(rest);
            changed |= left != stack.getStackSize();
        }
        return changed ? remaining : stacks;
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        // GT may query drops before breakBlock, including previews. Only destruction can move the ingredients.
        if (bufferedInputs.isEmpty() && pendingRefund.isEmpty()) return;
        if (dropTicket.isEmpty()) dropTicket = UUID.randomUUID()
            .toString();
        tag.setString(TICKET_KEY, dropTicket);
    }

    private static String recoveryKey(IGregTechTileEntity base) {
        return "at:" + base.getOwnerUuid()
            + ":"
            + base.getWorld().provider.dimensionId
            + ":"
            + base.getXCoord()
            + ":"
            + base.getYCoord()
            + ":"
            + base.getZCoord();
    }

    @Override
    public void onBlockDestroyed() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide() && (!bufferedInputs.isEmpty() || !pendingRefund.isEmpty())) {
            ArcaneRefundData data = ArcaneRefundData.get(base.getWorld());
            // Some removals skip getDrops entirely. Let the same owner recover at this position in that case.
            if (dropTicket.isEmpty()) dropTicket = recoveryKey(base);
            data.move(pendingRefund, dropTicket);
            for (Map.Entry<BufferedInputs, Long> entry : bufferedInputs.entrySet()) {
                for (ItemStack stack : entry.getKey()
                    .unitInputs()) {
                    NBTTagCompound encoded = new NBTTagCompound();
                    AEItemStack.create(stack)
                        .setStackSize(Math.multiplyExact(stack.stackSize, entry.getValue()))
                        .writeToNBT(encoded);
                    data.add(dropTicket, encoded);
                }
            }
            bufferedInputs.clear();
            pendingRefund = dropTicket;
            // Give every distinct entry one chance before the hatch leaves the network.
            retryRefund(data, Integer.MAX_VALUE);
        }
        super.onBlockDestroyed();
    }

    private void retryRefund(ArcaneRefundData data, int limit) {
        if (!isActive()) return;
        boolean pending = data.retry(pendingRefund, limit, tag -> {
            IAEItemStack stack = AEItemStack.loadItemStackFromNBT(tag);
            if (stack == null) return tag.getLong("Cnt");
            List<IAEItemStack> left = injectIntoNetwork(Collections.singletonList(stack));
            return left.isEmpty() ? 0L
                : left.get(0)
                    .getStackSize();
        });
        if (!pending) {
            pendingRefund = "";
            markDirty();
        }
    }
    // endregion

    // region AE2 grid proxy

    @Override
    public AENetworkProxy getProxy() {
        if (gridProxy == null) {
            gridProxy = new AENetworkProxy(this, "proxy", getStackForm(1), true);
            gridProxy.setFlags(GridFlags.REQUIRE_CHANNEL);
            updateValidGridProxySides();
        }
        return gridProxy;
    }

    private void updateValidGridProxySides() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || gridProxy == null) return;
        gridProxy.setValidSides(EnumSet.of(base.getFrontFacing()));
    }

    @Override
    public void onFirstTick(IGregTechTileEntity aBaseMetaTileEntity) {
        super.onFirstTick(aBaseMetaTileEntity);
        getProxy().onReady();
        updateValidGridProxySides();
        if (!aBaseMetaTileEntity.isServerSide()) return;
        ArcaneRefundData data = ArcaneRefundData.get(aBaseMetaTileEntity.getWorld());
        String recovery = recoveryKey(aBaseMetaTileEntity);
        if (redeemTicket || data.contains(recovery)) {
            // Claim once, even if a duplicate drop was made. A normal chunk reload keeps its private key.
            String claimed = UUID.randomUUID()
                .toString();
            data.move(pendingRefund, claimed);
            data.move(recovery, claimed);
            pendingRefund = data.contains(claimed) ? claimed : "";
            redeemTicket = false;
            markDirty();
        }
    }

    @Override
    public void onFacingChange() {
        updateValidGridProxySides();
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection forgeDirection) {
        return isOutputFacing(forgeDirection) ? AECableType.SMART : AECableType.NONE;
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        return getProxy().getNode();
    }

    @Override
    public DimensionalCoord getLocation() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        return new DimensionalCoord(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    @Override
    public void gridChanged() {
        markPatternsDirty();
    }

    @Override
    public void securityBreak() {}

    @MENetworkEventSubscribe
    public void powerChangeME(MENetworkPowerStatusChange change) {
        markPatternsDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null) base.setActive(isActive());
    }

    @MENetworkEventSubscribe
    public void bootChangeME(MENetworkBootingStatusChange change) {
        markPatternsDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null) base.setActive(isActive());
    }

    @MENetworkEventSubscribe
    public void channelChangeME(MENetworkChannelsChanged change) {
        markPatternsDirty();
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null) base.setActive(isActive());
    }

    public boolean isActive() {
        return getProxy().isActive();
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        getProxy().writeToNBT(aNBT);
        if (!pendingRefund.isEmpty()) aNBT.setString(redeemTicket ? TICKET_KEY : REFUND_KEY, pendingRefund);
        NBTTagList buffered = new NBTTagList();
        bufferedInputs.forEach((inputs, count) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag(
                "pattern",
                inputs.pattern()
                    .getItemStack()
                    .writeToNBT(new NBTTagCompound()));
            NBTTagList materials = new NBTTagList();
            for (ItemStack stack : inputs.unitInputs()) materials.appendTag(stack.writeToNBT(new NBTTagCompound()));
            entry.setTag("materials", materials);
            entry.setLong("operations", count);
            buffered.appendTag(entry);
        });
        aNBT.setTag("bufferedArcaneInputs", buffered);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        disableSort = true;
        disableFilter = true;
        redeemTicket = aNBT.hasKey(TICKET_KEY);
        pendingRefund = aNBT.getString(redeemTicket ? TICKET_KEY : REFUND_KEY);
        dropTicket = "";
        if (aNBT.hasKey("proxy")) getProxy().readFromNBT(aNBT);
        bufferedInputs.clear();
        NBTTagList buffered = aNBT.getTagList("bufferedArcaneInputs", 10);
        for (int i = 0; i < buffered.tagCount(); i++) {
            NBTTagCompound entry = buffered.getCompoundTagAt(i);
            ItemStack pattern = ItemStack.loadItemStackFromNBT(entry.getCompoundTag("pattern"));
            long count = entry.getLong("operations");
            if (pattern == null || count <= 0) continue;
            NBTTagList materials = entry.getTagList("materials", 10);
            List<ItemStack> unitInputs = new ArrayList<>(materials.tagCount());
            for (int j = 0; j < materials.tagCount(); j++) {
                ItemStack stack = ItemStack.loadItemStackFromNBT(materials.getCompoundTagAt(j));
                if (stack != null && stack.stackSize > 0) unitInputs.add(stack);
            }
            if (unitInputs.size() == materials.tagCount() && !unitInputs.isEmpty()) {
                bufferedInputs.put(BufferedInputs.of(pattern, unitInputs), count);
            }
        }
        markPatternsDirty();
    }

    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTimer) {
        if (aBaseMetaTileEntity.isServerSide() && aBaseMetaTileEntity.hasInventoryBeenModified()) {
            markPatternsDirty();
        }
        super.onPostTick(aBaseMetaTileEntity, aTimer);
        if (!aBaseMetaTileEntity.isServerSide()) return;

        aBaseMetaTileEntity.setActive(isActive());
        if (!pendingRefund.isEmpty() && aTimer % 20 == 0) {
            retryRefund(ArcaneRefundData.get(aBaseMetaTileEntity.getWorld()), RETRY_LIMIT);
        }
        // Retry the pattern change until the grid accepts it: a network that was offline/unpowered at the first attempt
        // would otherwise never learn about the patterns.
        if (patternsDirty && aTimer % 20 == 0 && postPatternChange()) {
            patternsDirty = false;
        }
    }

    private void markPatternsDirty() {
        patternsDirty = true;
    }

    /** @return whether the pattern change event was posted to a live grid. */
    private boolean postPatternChange() {
        final AENetworkProxy proxy = getProxy();
        if (!proxy.isReady()) return false;
        try {
            if (proxy.getGrid() == null) return false;
            proxy.getGrid()
                .postEvent(new MENetworkCraftingPatternChange(this, proxy.getNode()));
            return true;
        } catch (GridAccessException ignored) {
            return false;
        }
    }
    // endregion

    // region textures

    @Override
    public ITexture getCasingTexture() {
        return TextureFactory.of(Casings.MagicCasing.getBlock(), Casings.MagicCasing.getBlockMeta());
    }

    @Override
    public ITexture[] getTexturesActive(ITexture aBaseTexture) {
        return new ITexture[] { aBaseTexture, TextureFactory.of(PATTERN_PROVIDER_OVERLAY) };
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture aBaseTexture) {
        return new ITexture[] { aBaseTexture, TextureFactory.of(PATTERN_PROVIDER_OVERLAY) };
    }
    // endregion
}
