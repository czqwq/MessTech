package com.refinedmods.refinedstorage.legacy;

import com.refinedmods.refinedstorage.legacy.render.RSRender;
import com.refinedmods.refinedstorage.legacy.wireless.RSWirelessKeys;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class RSClientProxy extends RefinedStorage.Proxy {

    @Override
    public void init() {
        RSRender.initialize();
        RSWirelessKeys.initialize();
    }
}
