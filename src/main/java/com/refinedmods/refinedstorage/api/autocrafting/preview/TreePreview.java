package com.refinedmods.refinedstorage.api.autocrafting.preview;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;

public record TreePreview(PreviewType type, @Nullable TreePreviewNode rootNode,
    List<ResourceAmount> outputsOfPatternWithCycle) {}
