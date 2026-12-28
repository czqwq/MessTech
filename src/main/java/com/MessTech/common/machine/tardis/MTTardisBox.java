package com.MessTech.common.machine.tardis;

import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;
import static gregtech.common.misc.WirelessNetworkManager.getUserEU;
import static gregtech.common.misc.WirelessNetworkManager.strongCheckOrAddUser;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.MessTech.client.render.MTTardisRenderer;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTUtility;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.RecipeCheckReason;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;
import gtneioreplugin.plugin.block.BlockDimensionDisplay;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import tectech.TecTech;
import tectech.recipe.EyeOfHarmonyRecipe;
import tectech.recipe.TecTechRecipeMaps;
import tectech.thing.CustomItemList;
import tectech.thing.metaTileEntity.multi.base.render.TTRenderedExtendedFacingTexture;

public final class MTTardisBox extends TardisStructure {

    private static IIconContainer screenOff;
    private static IIconContainer screenOn;
    private boolean renderEye = true;
    private NBTTagCompound unreadableJob;
    private UUID account;
    int arrays;
    long plasma;
    TardisCycle quote;
    TardisBatch batch;

    public static MTTardisBox standard(int id) {
        return new MTTardisBox(id, "MTTardisBoxStandard", "machine.tardis.name", TardisBlueprint.standard());
    }

    public static MTTardisBox legacy(int id) {
        return new MTTardisBox(id, "MTTardisBox", "machine.tardis.legacy.name", TardisBlueprint.legacy());
    }

    private MTTardisBox(int id, String name, String key, TardisBlueprint plan) {
        super(id, name, translateToLocal(key), plan);
    }

    private MTTardisBox(String name, TardisBlueprint plan) {
        super(name, plan);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTTardisBox(mName, plan);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return TecTechRecipeMaps.eyeOfHarmonyRecipes;
    }

    @Override
    public int getMaxParallelRecipes() {
        return TardisCycle.parallelFor(arrays);
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return true;
    }

    @Override
    protected float getSpeedBonus() {
        return 1.0F;
    }

    @Override
    public boolean supportsPowerPanel() {
        return false;
    }

    @Override
    public boolean supportsVoidProtection() {
        return false;
    }

    @Override
    public boolean supportsInputSeparation() {
        return false;
    }

    @Override
    public boolean supportsBatchMode() {
        return false;
    }

    @Override
    public boolean supportsSingleRecipeLocking() {
        return false;
    }

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return false;
    }

    private int readBus() {
        var bus = mInputBusses.get(0);
        ItemStack[] inventory = bus.getRealInventory();
        ItemStack array = CustomItemList.astralArrayFabricator.get(1);
        int circuit = -1;
        int previous = arrays;
        for (int i = 0; i < inventory.length; i++) {
            ItemStack stack = inventory[i];
            if (stack == null) continue;
            if (circuit < 0 && GTUtility.isAnyIntegratedCircuit(stack)) circuit = stack.getItemDamage();
            if (i == bus.getCircuitSlot() || stack.stackSize <= 0 || !stack.isItemEqual(array)) continue;
            int insert = Math.min(stack.stackSize, TardisCycle.ARRAY_LIMIT - arrays);
            arrays += insert;
            stack.stackSize -= insert;
        }
        if (arrays != previous) {
            bus.updateSlots();
            bus.markDirty();
            markDirty();
        }
        return Math.max(0, circuit);
    }

    private void fillPlasma(long required) {
        FluidStack fluid = Materials.RawStarMatter.getFluid(1);
        for (var hatch : mInputHatches) {
            if (plasma >= required) break;
            int wanted = (int) Math.min(Integer.MAX_VALUE, required - plasma);
            FluidStack taken = hatch.drain(ForgeDirection.UNKNOWN, fluid, wanted, true);
            if (taken != null && taken.amount > 0) {
                plasma += taken.amount;
                hatch.markDirty();
                markDirty();
            }
        }
    }

    @Override
    @Nonnull
    public CheckRecipeResult checkProcessing() {
        if (!operational()) return CheckRecipeResultRegistry.NO_RECIPE;
        if (unreadableJob != null) return SimpleCheckRecipeResult.ofFailure("mt_tardis_saved");
        if (batch != null) {
            if (batch.complete()) return SimpleCheckRecipeResult.ofFailure("mt_tardis_pending");
            return resumeBatch();
        }
        quote = null;
        int circuit = readBus();
        ItemStack planet = getControllerSlot();
        if (planet == null) return SimpleCheckRecipeResult.ofFailure("no_planet_block");
        if (TecTech.eyeOfHarmonyRecipeStorage == null) return CheckRecipeResultRegistry.NO_RECIPE;
        EyeOfHarmonyRecipe recipe = TecTech.eyeOfHarmonyRecipeStorage.recipeLookUp(planet);
        if (recipe == null) return CheckRecipeResultRegistry.NO_RECIPE;
        if (recipe.getSpacetimeCasingTierRequired() > 8) {
            return CheckRecipeResultRegistry.insufficientMachineTier((int) recipe.getSpacetimeCasingTierRequired());
        }
        UUID owner = getBaseMetaTileEntity().getOwnerUuid();
        if (owner == null) return SimpleCheckRecipeResult.ofFailure("mt_tardis_owner");
        if (!owner.equals(account)) {
            strongCheckOrAddUser(owner);
            account = owner;
        }

        TardisBatch planned;
        try {
            quote = TardisCycle.plan(
                arrays,
                circuit,
                recipe.getRecipeTimeInTicks(),
                recipe.getHeliumRequirement(),
                recipe.getEUStartCost());
            fillPlasma(quote.plasma());
            if (plasma < quote.plasma()) return SimpleCheckRecipeResult.ofFailure("no_stellar_plasma");
            if (getUserEU(owner).compareTo(quote.energy()) < 0) {
                return CheckRecipeResultRegistry.insufficientStartupPower(quote.energy());
            }
            // Resolve every output and reject an unrepresentable count before the irrevocable debit.
            planned = TardisBatch.prepare(recipe, quote);
        } catch (ArithmeticException | IllegalArgumentException e) {
            return SimpleCheckRecipeResult.ofFailure("mt_tardis_range");
        }
        if (!addEUToGlobalEnergyMap(
            owner,
            quote.energy()
                .negate())) {
            return CheckRecipeResultRegistry.insufficientStartupPower(quote.energy());
        }
        plasma -= quote.plasma();
        batch = planned;
        return resumeBatch();
    }

    private CheckRecipeResult resumeBatch() {
        restoreProgress();
        markDirty();
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private void restoreProgress() {
        quote = batch.cycle;
        mMaxProgresstime = quote.ticks();
        mProgresstime = batch.elapsed();
        lastParallel = quote.parallel();
        mEfficiency = mEfficiencyIncrease = 10_000;
        lEUt = mEUt = 0;
    }

    @Override
    public void stopMachine(@Nonnull ShutDownReason reason) {
        if (reason == ShutDownReasonRegistry.STRUCTURE_INCOMPLETE && batch != null) {
            // A missing hatch or an unloaded chunk must pause a prepaid job without disabling automatic resume.
            // The batch owns elapsed time and the rolled balances. No work or delivery occurs until operational().
            mMaxProgresstime = mProgresstime = 0;
            return;
        }
        super.stopMachine(reason);
    }

    @Override
    protected void runMachine(IGregTechTileEntity tile, long tick) {
        if (!operational()) return;
        if (batch != null && batch.complete()) {
            flush();
        } else if (batch != null && mMaxProgresstime == 0 && tile.isAllowedToWork()) {
            // GT can reset its counters on a transient structure stop. This batch is already paid and rolled.
            restoreProgress();
        }
        // Wireless deposits and receipts larger than the combined hatch capacities need independent retries.
        if (mMaxProgresstime == 0 && tick % 20 == 0) scheduleRecipeCheck(RecipeCheckReason.THROTTLED);
        super.runMachine(tile, tick);
    }

    @Override
    protected void incrementProgressTime() {
        batch.advance();
        mProgresstime = batch.elapsed();
    }

    @Override
    protected void outputAfterRecipe() {
        flush();
    }

    private void flush() {
        if (batch == null || !batch.complete() || !operational()) return;
        var items = (MTEHatchOutputBusME) mOutputBusses.get(0);
        var fluids = (MTEHatchOutputME) mOutputHatches.get(0);
        if (batch.deliver(items, fluids)) {
            if (batch.empty()) {
                batch = null;
                quote = null;
                scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
            }
            markDirty();
        }
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity tile, EntityPlayer player) {
        ItemStack held = player.getHeldItem();
        if (getControllerSlot() == null && held != null
            && held.stackSize > 0
            && GTUtility.getBlockFromStack(held) instanceof BlockDimensionDisplay) {
            if (tile.isServerSide()) {
                mInventory[getControllerSlotIndex()] = held.splitStack(1);
                if (held.stackSize == 0) player.setCurrentItemOrArmor(0, null);
                player.inventory.markDirty();
                markDirty();
                scheduleRecipeCheck(RecipeCheckReason.IMMEDIATE);
            }
            return true;
        }
        return super.onRightclick(tile, player);
    }

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer player,
        float x, float y, float z, ItemStack tool) {
        if (!getBaseMetaTileEntity().isServerSide()) return true;
        if (batch != null || unreadableJob != null) {
            GTUtility.sendChatTrans(player, "eoh.rightclick.wirecutter.1");
            return true;
        }
        int before = arrays;
        while (arrays > 0 && player.inventory.getFirstEmptyStack() != -1) {
            ItemStack stack = CustomItemList.astralArrayFabricator.get(Math.min(arrays, 64));
            int offered = stack.stackSize;
            player.inventory.addItemStackToInventory(stack);
            int accepted = offered - stack.stackSize;
            if (accepted <= 0) break;
            arrays -= accepted;
        }
        quote = null;
        player.inventory.markDirty();
        markDirty();
        GTUtility.sendChatTrans(player, "machine.tardis.returned", before - arrays, arrays);
        return true;
    }

    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer player, float x, float y, float z,
        ItemStack tool) {
        if (!getBaseMetaTileEntity().isServerSide()) return;
        renderEye = !renderEye;
        markDirty();
        GTUtility.sendChatTrans(player, "GT5U.machines.animations." + (renderEye ? "enabled" : "disabled"));
    }

    @Override
    public byte getUpdateData() {
        if (!mMachine) return 0;
        int eye = renderEye && batch != null && !batch.complete() && mMaxProgresstime > 0 ? batch.tier + 1 : 0;
        return (byte) (0x10 | eye);
    }

    @Override
    public void onValueUpdate(byte value) {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (tile != null && tile.isClientSide()) {
            MTTardisRenderer.update(tile, value, plan.controllerZ, plan.eyeY - plan.controllerY);
        }
    }

    private void writeState(NBTTagCompound tag) {
        if (arrays != 0) tag.setInteger("tardisArrays", arrays);
        else tag.removeTag("tardisArrays");
        if (plasma != 0) tag.setLong("tardisPlasma", plasma);
        else tag.removeTag("tardisPlasma");
        if (!renderEye) tag.setBoolean("tardisHideEye", true);
        else tag.removeTag("tardisHideEye");
        if (batch != null) tag.setTag("tardisBatch", batch.write());
        else if (unreadableJob != null) tag.setTag("tardisBatch", unreadableJob);
        else tag.removeTag("tardisBatch");
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        writeState(tag);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        writeState(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        arrays = Math.max(0, Math.min(TardisCycle.ARRAY_LIMIT, tag.getInteger("tardisArrays")));
        plasma = Math.max(0, tag.getLong("tardisPlasma"));
        renderEye = !tag.getBoolean("tardisHideEye");
        int savedDuration = mMaxProgresstime;
        int savedProgress = mProgresstime;
        mMaxProgresstime = mProgresstime = 0;
        mRunningOnLoad = false;
        lEUt = mEUt = 0;
        batch = null;
        quote = null;
        unreadableJob = null;
        if (tag.hasKey("tardisBatch")) {
            NBTTagCompound saved = tag.getCompoundTag("tardisBatch");
            try {
                batch = TardisBatch.read(saved, savedProgress, savedDuration);
                quote = batch.cycle;
                if (!batch.complete() && savedDuration > 0) {
                    restoreProgress();
                    mRunningOnLoad = true;
                }
            } catch (RuntimeException e) {
                // Missing registry entries must not discard a paid batch or permit a second debit.
                unreadableJob = saved;
            }
        }
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new TardisGui(this);
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger("arrays", arrays);
        tag.setInteger("checked", checked());
        tag.setInteger("built", built());
        if (quote != null) {
            tag.setInteger("circuit", quote.overclock());
            tag.setString("cost", quote.displayEnergy());
        }
        if (problem() != null) {
            tag.setIntArray("missing", new int[] { problem().x(), problem().y(), problem().z() });
        }
        tag.setBoolean("pending", batch != null && batch.complete());
    }

    @Override
    public void getWailaBody(ItemStack item, List<String> tip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(item, tip, accessor, config);
        NBTTagCompound tag = accessor.getNBTData();
        if (tag.hasKey("missing")) {
            int[] p = tag.getIntArray("missing");
            if (p.length == 3) tip.add(translateToLocalFormatted("machine.tardis.gui.missing", p[0], p[1], p[2]));
        } else if (tag.getInteger("built") > 0) {
            tip.add(
                translateToLocalFormatted("machine.tardis.gui.build", tag.getInteger("built"), plan.blocks));
        } else if (tag.getBoolean("incompleteStructure")) {
            tip.add(
                translateToLocalFormatted("machine.tardis.gui.scan", tag.getInteger("checked"), plan.chunkCount));
        } else {
            tip.add(translateToLocalFormatted("machine.tardis.gui.arrays", tag.getInteger("arrays")));
            if (tag.hasKey("cost")) {
                tip.add(
                    translateToLocalFormatted(
                        "machine.tardis.gui.energy",
                        tag.getInteger("circuit"),
                        tag.getString("cost")));
            }
            if (tag.getBoolean("pending")) tip.add(translateToLocal("GT5U.gui.text.recipe_result.mt_tardis_pending"));
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerIcons(IIconRegister icons) {
        screenOff = Textures.BlockIcons.custom(Mods.GregTech.resourceDomain, "iconsets/EM_BHG");
        screenOn = Textures.BlockIcons.custom(Mods.GregTech.resourceDomain, "iconsets/EM_BHG_ACTIVE");
        super.registerIcons(icons);
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
        boolean active, boolean redstone) {
        ITexture casing = Casings.UltimateMolecularCasing.getCasingTexture();
        return side == facing
            ? new ITexture[] { casing, new TTRenderedExtendedFacingTexture(active ? screenOn : screenOff) }
            : new ITexture[] { casing };
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(translateToLocal("machine.tardis.machinetype"))
            .addInfo(translateToLocal("machine.tardis.tooltip.desc"))
            .addInfo(translateToLocal("machine.tardis.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("machine.tardis.tooltip.process.header"))
            .addInfo(translateToLocal("machine.tardis.tooltip.process.planet"))
            .addInfo(translateToLocal("machine.tardis.tooltip.process.arrays"))
            .addInfo(translateToLocal("machine.tardis.tooltip.process.plasma"))
            .addInfo(translateToLocal("machine.tardis.tooltip.process.output"))
            .addSeparator()
            .addInfo(translateToLocal("machine.tardis.tooltip.power.header"))
            .addInfo(translateToLocal("machine.tardis.tooltip.power.circuit"))
            .addInfo(translateToLocal("machine.tardis.tooltip.power.debit"))
            .addInfo(translateToLocal("machine.tardis.tooltip.power.limit"))
            .addSeparator()
            .addInfo(translateToLocal("machine.tardis.tooltip.details"))
            .addInfo(translateToLocal("machine.tardis.tooltip.details.hint"))
            .beginStructureBlock(plan.width, plan.height, plan.width, false)
            .addController(translateToLocal(plan.controllerKey))
            .addInputBus("1", translateToLocal("machine.tardis.port.bus"), 1)
            .addInputHatch("2", translateToLocal("machine.tardis.port.hatch"), 2)
            .addOutputBus("1", translateToLocal("machine.tardis.port.items"), 3)
            .addOutputHatch("1", translateToLocal("machine.tardis.port.fluids"), 4);
        for (int id = 1; id < TardisBlueprint.CONTROLLER; id++) {
            tt.addCasing(
                Integer.toString(plan.count(id)),
                TardisMaterial.get(id)
                    .stack()
                    .getDisplayName(),
                false);
        }
        return tt.toolTipFinisher();
    }
}
