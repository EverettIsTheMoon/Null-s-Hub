package com.nullhub.nullcast.core;

import java.io.IOException;

/** The TV answered but refused; {@link #reason} is one of the Wire.REJECT_ values. */
public final class RejectedException extends IOException {
    public final int reason;

    RejectedException(int reason) {
        super("rejected: " + reason);
        this.reason = reason;
    }
}
