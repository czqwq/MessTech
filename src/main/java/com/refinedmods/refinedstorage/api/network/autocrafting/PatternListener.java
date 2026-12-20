package com.refinedmods.refinedstorage.api.network.autocrafting;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;

public interface PatternListener {

    void onAdded(Pattern pattern);

    void onRemoved(Pattern pattern);
}
