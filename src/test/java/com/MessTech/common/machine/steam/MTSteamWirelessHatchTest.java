package com.MessTech.common.machine.steam;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;

/** StructureLib's standard InputHatch and OutputHatch elements test these GT types. */
public class MTSteamWirelessHatchTest {

    @Test
    public void uplinkOccupiesAStandardFluidOutputOnly() {
        assertTrue(MTEHatchOutput.class.isAssignableFrom(MTSteamWirelessUploadHatch.class));
        assertFalse(MTEHatchInput.class.isAssignableFrom(MTSteamWirelessUploadHatch.class));
    }

    @Test
    public void downlinkOccupiesAStandardFluidInputOnly() {
        assertTrue(MTEHatchInput.class.isAssignableFrom(MTSteamWirelessDownloadHatch.class));
        assertFalse(MTEHatchOutput.class.isAssignableFrom(MTSteamWirelessDownloadHatch.class));
    }
}
