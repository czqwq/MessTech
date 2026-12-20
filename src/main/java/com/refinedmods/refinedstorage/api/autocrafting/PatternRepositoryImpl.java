package com.refinedmods.refinedstorage.api.autocrafting;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

public class PatternRepositoryImpl implements PatternRepository {

    private final Set<Pattern> patterns = new LinkedHashSet<>();
    private final Set<Pattern> patternsView = Collections.unmodifiableSet(patterns);
    private final Map<ResourceKey, Map<Pattern, Integer>> patternsByOutput = new HashMap<>();
    private final Set<ResourceKey> outputsView = Collections.unmodifiableSet(patternsByOutput.keySet());

    @Override
    public void add(final Pattern pattern, final int priority) {
        patterns.add(pattern);
        for (final ResourceAmount output : pattern.layout()
            .outputs()) {
            patternsByOutput.computeIfAbsent(output.resource(), k -> new LinkedHashMap<>())
                .put(pattern, priority);
        }
    }

    @Override
    public void update(final Pattern pattern, final int priority) {
        if (patterns.contains(pattern)) {
            add(pattern, priority);
        }
    }

    @Override
    public void remove(final Pattern pattern) {
        patterns.remove(pattern);
        for (final ResourceAmount output : pattern.layout()
            .outputs()) {
            final Map<Pattern, Integer> holders = patternsByOutput.get(output.resource());
            if (holders == null) {
                continue;
            }
            holders.remove(pattern);
            if (holders.isEmpty()) {
                patternsByOutput.remove(output.resource());
            }
        }
    }

    @Override
    public List<Pattern> getByOutput(final ResourceKey output) {
        final Map<Pattern, Integer> holders = patternsByOutput.get(output);
        if (holders == null) {
            return Collections.emptyList();
        }
        if (holders.size() == 1) {
            return Collections.singletonList(
                holders.keySet()
                    .iterator()
                    .next());
        }
        // A heap only guarantees the first choice. Sort every fallback while retaining insertion order on ties.
        return holders.entrySet()
            .stream()
            .sorted(
                Map.Entry.<Pattern, Integer>comparingByValue()
                    .reversed())
            .map(Map.Entry::getKey)
            .toList();
    }

    @Override
    public Set<ResourceKey> getOutputs() {
        return outputsView;
    }

    @Override
    public Set<Pattern> getAll() {
        return patternsView;
    }
}
