package com.refinedmods.refinedstorage.api.network.energy;

public interface EnergyProvider {

    long getStored();

    long getCapacity();

    long extract(long amount);

    default boolean contains(final EnergyProvider energyProvider) {
        return false;
    }
}
