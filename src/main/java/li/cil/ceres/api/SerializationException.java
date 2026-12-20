/* SPDX-License-Identifier: MIT */
/* Ceres 0.0.7, see META-INF/oc2/LICENSE-ceres.txt. */

package li.cil.ceres.api;

public final class SerializationException extends RuntimeException {

    public SerializationException() {}

    public SerializationException(final String message) {
        super(message);
    }

    public SerializationException(final Throwable cause) {
        super(cause);
    }

    public SerializationException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
