package com.GTLeisure.common.ae2;

/**
 * Implemented by the AE2 grid nodes owned by GTLeisure that need a capacity other than AE2's native 8/32.
 *
 * <p>
 * GTLeisure installs its own late mixin on {@code GridNode#getMaxChannels()} which consults this interface. MessTech's
 * separate {@code IMTChannelCapacity} mixin remains untouched for MessTech's own ultra dense cables.
 */
public interface IChannelCapacity {

    /** @return the number of channels this node can carry. */
    int channelCapacity();
}
