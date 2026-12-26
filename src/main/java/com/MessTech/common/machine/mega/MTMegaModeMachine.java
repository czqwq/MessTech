package com.MessTech.common.machine.mega;

import static com.MessTech.common.machine.mega.MegaShape.MAIN;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.gui.base.MTMultiMachineBaseGui;
import com.MessTech.common.machine.Base.MTMultiMachineBase;
import com.cleanroommc.modularui.drawable.UITexture;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;

import gregtech.api.interfaces.tileentity.ICasingTextureProvider;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTUtility;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/** Both production machines have a mode switch and the same input, output and power requirements. */
abstract class MTMegaModeMachine<T extends MTMegaModeMachine<T>> extends MTMultiMachineBase<T>
    implements ISurvivalConstructable, ICasingTextureProvider {

    private final MegaShape shape;

    MTMegaModeMachine(int id, String name, String regionalName, MegaShape shape) {
        super(id, name, regionalName);
        this.shape = shape;
    }

    MTMegaModeMachine(String name, MegaShape shape) {
        super(name);
        this.shape = shape;
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        if (!checkPiece(MAIN, shape.horizontal, shape.vertical, 0, errors)) return;
        checkHasInputBus(errors);
        checkHasInputHatch(errors);
        checkHasOutputBus(errors);
        checkHasAnyEnergy(errors);
    }

    @Override
    public final void construct(ItemStack trigger, boolean hintsOnly) {
        buildPiece(MAIN, trigger, hintsOnly, shape.horizontal, shape.vertical, 0);
    }

    @Override
    public final int survivalConstruct(ItemStack trigger, int budget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(MAIN, trigger, shape.horizontal, shape.vertical, 0, budget, env, false, true);
    }

    @Override
    public int totalMachineMode() {
        return 2;
    }

    @Override
    public void setMachineMode(int index) {
        super.setMachineMode(index >= 0 && index < totalMachineMode() ? index : 0);
        for (var bus : mInputBusses) bus.mRecipeMap = getRecipeMap();
        for (var hatch : mInputHatches) setHatchRecipeMap(hatch);
    }

    @Override
    public final void onScrewdriverRightClick(ForgeDirection side, EntityPlayer player, float x, float y, float z,
        ItemStack tool) {
        setMachineMode(nextMachineMode());
        if (player != null) GTUtility.sendChatToPlayer(player, getMachineModeName());
    }

    protected abstract UITexture[] modeIcons();

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MTMultiMachineBaseGui<>(this) {

            @Override
            protected boolean shouldDisplayRecipeLock() {
                return false;
            }
        }.withMachineModeIcons(modeIcons());
    }

    @Override
    public final boolean supportsSingleRecipeLocking() {
        // Changing a specimen or adding imprints must take effect even with unchanged inputs.
        return false;
    }

    @Override
    public final boolean supportsInputSeparation() {
        return false;
    }

    @Override
    public final boolean isInputSeparationEnabled() {
        return false;
    }

    @Override
    protected final boolean isEnablePerfectOverclock() {
        return true;
    }

    @Override
    protected final float getSpeedBonus() {
        return 1.0F;
    }

    @Override
    protected final int getLimitedMaxParallel() {
        return getTrueParallel();
    }
}
