package com.MessTech.common.mixin.late;

import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.machine.steam.MTSteamRegistration;
import com.MessTech.common.machine.steam.MTSteamWirelessDownloadHatch;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.HatchElementBuilder;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBlockBase;

/**
 * GT already reads regular input tanks for stored steam, but its steam slot, capacity and drain code only recognise
 * locked custom tanks. Keep one real GT input hatch in mInputHatches, with no proxy tank or duplicate registration.
 */
@Mixin(value = MTESteamMultiBlockBase.class, remap = false)
public abstract class MixinSteamMultiBlock_Downlink {

    @Inject(method = "buildSteamInput", at = @At("RETURN"), require = 1)
    private static <T extends MTESteamMultiBlockBase<T>> void messtech$allowDownlink(Class<T> controller,
        CallbackInfoReturnable<HatchElementBuilder<T>> cir) {
        cir.getReturnValue()
            .hatchIds(31040, MTSteamRegistration.DOWNLOAD_ID)
            .shouldReject(
                machine -> !machine.mSteamInputFluids.isEmpty()
                    || MTSteamWirelessDownloadHatch.findIn(machine.mInputHatches) != null);
    }

    @Inject(method = "addSteamInputFluidHatch", at = @At("HEAD"), cancellable = true, require = 1)
    private void messtech$attachDownlink(IGregTechTileEntity tile, int casing, CallbackInfoReturnable<Boolean> cir) {
        MTESteamMultiBlockBase<?> machine = (MTESteamMultiBlockBase<?>) (Object) this;
        if (MTSteamWirelessDownloadHatch.findIn(machine.mInputHatches) != null) {
            cir.setReturnValue(false);
        } else if (tile != null && tile.getMetaTileEntity() instanceof MTSteamWirelessDownloadHatch) {
            cir.setReturnValue(machine.mSteamInputFluids.isEmpty() && machine.addInputHatchToMachineList(tile, casing));
        }
    }

    @Inject(method = "checkHasSteamInput", at = @At("HEAD"), cancellable = true, require = 1)
    private void messtech$checkDownlink(List<StructureError> errors, CallbackInfo ci) {
        MTESteamMultiBlockBase<?> machine = (MTESteamMultiBlockBase<?>) (Object) this;
        if (MTSteamWirelessDownloadHatch.findIn(machine.mInputHatches) != null) ci.cancel();
    }

    @Inject(method = "getTotalSteamCapacity", at = @At("RETURN"), cancellable = true, require = 1)
    private void messtech$downlinkCapacity(CallbackInfoReturnable<Integer> cir) {
        MTESteamMultiBlockBase<?> machine = (MTESteamMultiBlockBase<?>) (Object) this;
        MTSteamWirelessDownloadHatch hatch = MTSteamWirelessDownloadHatch.findIn(machine.mInputHatches);
        if (hatch != null) {
            cir.setReturnValue(
                (int) Math.min(Integer.MAX_VALUE, (long) cir.getReturnValueI() + hatch.getRealCapacity()));
        }
    }

    @Inject(
        method = "depleteInput(Lnet/minecraftforge/fluids/FluidStack;)Z",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void messtech$drainDownlink(FluidStack request, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || request == null || request.amount <= 0 || !GTModHandler.isSteam(request)) return;
        MTESteamMultiBlockBase<?> machine = (MTESteamMultiBlockBase<?>) (Object) this;
        MTSteamWirelessDownloadHatch hatch = MTSteamWirelessDownloadHatch.findIn(machine.mInputHatches);
        if (hatch == null) return;
        FluidStack available = hatch.drain(request.amount, false);
        if (available != null && available.amount == request.amount && available.isFluidEqual(request)) {
            FluidStack drained = hatch.drain(request.amount, true);
            cir.setReturnValue(drained != null && drained.amount == request.amount);
        }
    }
}
