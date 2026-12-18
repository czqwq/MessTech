package com.MessTech.common.items;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;

/** World-owned contents for mineral disks. The physical item only carries its UUID. */
public final class MEOreDiskSavedData extends MTDiskSavedData {

    private static final String DATA_NAME = "messtech_ore_disks";

    public MEOreDiskSavedData(String name) {
        super(name);
    }

    static MEOreDiskSavedData get() {
        return get(DATA_NAME, MEOreDiskSavedData.class, MEOreDiskSavedData::new);
    }

    MTDiskContents<IAEItemStack> open(String id) {
        return index(id, AEItemStack::loadItemStackFromNBT);
    }
}
