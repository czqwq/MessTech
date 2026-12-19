package com.MessTech.common.machine.steam;

import gregtech.api.casing.Casings;
import gregtech.common.tileentities.machines.multi.MTELargeBoilerBronze;
import gregtech.common.tileentities.machines.multi.MTELargeBoilerSteel;
import gregtech.common.tileentities.machines.multi.MTELargeBoilerTitanium;
import gregtech.common.tileentities.machines.multi.MTELargeBoilerTungstenSteel;

/** One GT large-boiler fuel unit purchases steam at the original rate for five times its original runtime. */
enum MTSteamBoilerTier {

    BRONZE(Casings.BronzePlatedBricks, Casings.BronzePipeCasing, Casings.BronzeFireboxCasing,
        MTELargeBoilerBronze.EUT_GENERATED, 200, false),
    STEEL(Casings.SolidSteelMachineCasing, Casings.SteelPipeCasing, Casings.SteelFireboxCasing,
        MTELargeBoilerSteel.EUT_GENERATED, 100, false),
    STAINLESS(Casings.CleanStainlessSteelMachineCasing, Casings.SteelPipeCasing, Casings.SteelFireboxCasing, 2_400, 50,
        false),
    TITANIUM(Casings.StableTitaniumMachineCasing, Casings.TitaniumPipeCasing, Casings.TitaniumFireboxCasing,
        MTELargeBoilerTitanium.EUT_GENERATED, 30, true),
    TUNGSTEN_STEEL(Casings.RobustTungstenSteelMachineCasing, Casings.TungstensteelPipeCasing,
        Casings.TungstensteelFireboxCasing, MTELargeBoilerTungstenSteel.EUT_GENERATED, 15, true);

    // StructureLib shape[z][top-down row]. Two riser stacks share the same header and firebox.
    // spotless:off
    static final String[][] SHAPE = {
        { "       ", "       ", "       ", "  PPP  ", "CCCCCCC", "CCCCCCC", "CCC~CCC", "HHHHHHH" },
        { " C   C ", " C   C ", " C   C ", "CCCCCCC", "CPP-PPC", "CPP-PPC", "CCCCCCC", "HHHHHHH" },
        { "CCC CCC", "CPC CPC", "CPPPPPC", "CPPPPPC", "C--P--C", "C--P--C", "CPPPPPC", "HHHHHHH" },
        { " C   C ", " C   C ", " C   C ", "CCCCCCC", "CPP-PPC", "CPP-PPC", "CCCCCCC", "HHHHHHH" },
        { "       ", "       ", "       ", "  PPP  ", "CCCCCCC", "CCCCCCC", "CCCCCCC", "HHHHHHH" }
    };
    // spotless:on

    final Casings casing;
    final Casings pipe;
    final Casings firebox;
    final int originalEUt;
    final int runtimePercent;
    final boolean highTier;

    MTSteamBoilerTier(Casings casing, Casings pipe, Casings firebox, int originalEUt, int runtimePercent,
        boolean highTier) {
        this.casing = casing;
        this.pipe = pipe;
        this.firebox = firebox;
        this.originalEUt = originalEUt;
        this.runtimePercent = runtimePercent;
        this.highTier = highTier;
    }

    long steamBudget(int rawBurnTicks) {
        return MTSteamBoilerMath.steamBudget(rawBurnTicks, originalEUt, runtimePercent);
    }

    int steamPerTick(int throttle, int overclock) {
        return MTSteamBoilerMath.steamPerTick(originalEUt, highTier, throttle, overclock);
    }
}
