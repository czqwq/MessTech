package com.refinedmods.refinedstorage.api.autocrafting.preview;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;

import java.util.List;

import org.jetbrains.annotations.Nullable;

public record TreePreview(PreviewType type, @Nullable TreePreviewNode rootNode,
                          List<ResourceAmount> outputsOfPatternWithCycle) {
}
