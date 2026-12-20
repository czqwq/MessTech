package com.refinedmods.refinedstorage.api.autocrafting.preview;

import java.util.List;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;

public record Preview(PreviewType type, List<PreviewItem> items, List<ResourceAmount> outputsOfPatternWithCycle) {}
