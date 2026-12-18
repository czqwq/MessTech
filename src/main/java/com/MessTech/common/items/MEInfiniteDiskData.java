package com.MessTech.common.items;

import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;

/** World-owned contents of UUID-backed infinite item and fluid disks. */
public final class MEInfiniteDiskData extends MTDiskSavedData {

    private static final String DATA_NAME = "messtech_infinite_disks";

    public MEInfiniteDiskData() {
        this(DATA_NAME);
    }

    public MEInfiniteDiskData(String name) {
        super(name);
    }

    public static MEInfiniteDiskData get() {
        return get(DATA_NAME, MEInfiniteDiskData.class, MEInfiniteDiskData::new);
    }

    <S extends IAEStack<S>> MTDiskContents<S> open(String id, IAEStackType<S> type) {
        return index(id + ":" + type.getId(), type::loadStackFromNBT);
    }
}
