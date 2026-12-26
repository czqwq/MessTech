// SPDX-License-Identifier: LGPL-3.0-or-later
// Adapted from Grihail/extended-height 1.1.4. MessTech embeds a conditional FML container and fixed-height mode.
package io.github.extendedheight;

import java.io.File;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.eventbus.EventBus;
import com.google.common.eventbus.Subscribe;

import cpw.mods.fml.common.DummyModContainer;
import cpw.mods.fml.common.LoadController;
import cpw.mods.fml.common.ModMetadata;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.relauncher.Side;
import io.github.extendedheight.client.ClientRanges;
import io.github.extendedheight.client.CubicClientHandler;
import io.github.extendedheight.core.EhConfig;
import io.github.extendedheight.core.MixinPlugin;
import io.github.extendedheight.core.gen.PlayerChunkQueue;
import io.github.extendedheight.core.gen.PregenScheduler;
import io.github.extendedheight.net.ExtPackets;

/** Advertise the original protocol only when the early plugin actually enabled the height mixins. */
public final class ExtendedHeightMod extends DummyModContainer {

    public static final String MODID = "extendedheight";
    public static final Logger LOG = LogManager.getLogger(MODID);
    public static final String VERSION = "1.1.4";

    public ExtendedHeightMod() {
        super(new ModMetadata());
        ModMetadata metadata = getMetadata();
        metadata.modId = MODID;
        metadata.name = "Extended Height (MessTech)";
        metadata.version = VERSION;
    }

    @Override
    public boolean registerBus(EventBus bus, LoadController controller) {
        bus.register(this);
        return true;
    }

    @Subscribe
    public void preInit(FMLPreInitializationEvent event) {
        if (MixinPlugin.mixinsDisabled())
            throw new IllegalStateException("Extended Height mixins were disabled externally");
        EhConfig.load(new File(event.getModConfigurationDirectory(), "extendedheight.cfg"));
        ExtPackets.register();
        if (event.getSide()
            .isClient()) {
            ClientRanges.init();
            CubicClientHandler.init();
        }
    }

    @Subscribe
    public void serverStarted(FMLServerStartedEvent event) {
        PregenScheduler.serverStarting();
        PlayerChunkQueue.serverStarting();
    }

    @Subscribe
    public void serverStopped(FMLServerStoppedEvent event) {
        PregenScheduler.serverStopped();
        PlayerChunkQueue.serverStopped();
    }

    public static String rejectionReason(Map<String, String> remoteMods, Side side) {
        return VERSION.equals(remoteMods.get(MODID)) ? null : "MessTech requires matching Extended Height " + VERSION;
    }
}
