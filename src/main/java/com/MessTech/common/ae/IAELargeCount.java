package com.MessTech.common.ae;

import java.math.BigInteger;

/** Transient exact total on AE item/fluid stacks; the public AE quantity remains a long. */
public interface IAELargeCount {

    /** Null while the quantity fits in a long. */
    BigInteger messtech$getLargeCount();

    /** Updates both the exact total and its long projection, discarding extra state once it fits again. */
    void messtech$setExactCount(BigInteger amount);
}
