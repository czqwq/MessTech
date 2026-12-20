package com.refinedmods.refinedstorage.api.autocrafting.calculation;

/**
 * A token that can be used to cancel an ongoing crafting calculation.
 * When {@link #isCancelled()} returns true, the calculation will stop as soon as possible by throwing a
 * {@link CancellationException}.
 */
public interface CancellationToken {

    CancellationToken NONE = new CancellationToken() {

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public void cancel() {
            // no op
        }
    };

    boolean isCancelled();

    void cancel();
}
