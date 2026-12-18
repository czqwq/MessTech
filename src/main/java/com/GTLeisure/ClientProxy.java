package com.GTLeisure;

import com.GTLeisure.client.WirelessKeyBindings;
import com.GTLeisure.common.util.TooltipFormattingCode;

import cpw.mods.fml.common.event.FMLPreInitializationEvent;

public class ClientProxy extends CommonProxy {

    @Override
    public void preInit(FMLPreInitializationEvent event) {
        super.preInit(event);
        WirelessKeyBindings.init();
        TooltipFormattingCode.initClient();
    }
}
