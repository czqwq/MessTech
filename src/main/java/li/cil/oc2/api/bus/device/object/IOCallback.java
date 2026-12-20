/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import li.cil.oc2.api.bus.device.io.IOInputStream;
import li.cil.oc2.api.bus.device.io.IOOutputStream;

/**
 * Exposes a public, non-static method to the OC2 mid-level device bus. Only explicitly annotated
 * methods are reachable. Callbacks return void and may accept one input stream, one output stream,
 * both (input first), or neither. Use {@link IOInputStream} and {@link IOOutputStream} for the guest's
 * little-endian numeric format, or ordinary byte streams for raw data.
 *
 * @see IODeviceDescription
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface IOCallback {

    /**
     * The method code identifying this method to the guest.
     * <p>
     * Must be unique within its declaring class and must be at most {@link #MAX_CODE}.
     * The value {@link #RESERVED_CODE} is a sentinel for an unavailable method.
     *
     * @return the method code.
     */
    int value();

    /**
     * The largest value {@link #value()} may take.
     */
    int MAX_CODE = 0xFE;

    /**
     * The method code the register layout reserves; writing it always faults.
     */
    int RESERVED_CODE = 0xFF;

    /**
     * The maximum size of the argument and result buffers, in bytes.
     * <p>
     * Arguments past this are rejected, and a method writing more results than this fails.
     */
    int MAX_DATA_SIZE = 256;

    /**
     * Allows automatically moving method invocation into the main thread.
     * <p>
     * Note that this will lead to dramatically slower method calls as viewed from
     * the caller as each call will take at least one tick (50ms).
     * <p>
     * Use this when the targeted method interacts with data that is not thread
     * safe, for example the level or any objects inside the level, such as
     * entities and block entities.
     *
     * @return {@code true} when to be executed on main thread; {@code false} otherwise.
     */
    boolean synchronize() default true;

    /**
     * The energy drained from the calling computer before each invocation.
     * <p>
     * When the computer does not have enough energy stored, the method is not invoked
     * and the call fails. Energy is not refunded if the method fails. Requires {@link #synchronize()}.
     *
     * @return the energy cost of a call.
     */
    int energy() default 0;

    /**
     * The name of this method, for documentation only. Computers call methods by {@link #value()}.
     * If left blank the name of the annotated method will be used.
     *
     * @return the name of the method.
     */
    String name() default "";

    /**
     * Optional documentation of this method.
     *
     * @return the description of the method.
     */
    String description() default "";

    /**
     * Optional documentation of the bytes this method takes as arguments.
     *
     * @return the description of the arguments.
     */
    String argumentsDescription() default "";

    /**
     * Optional documentation of the bytes this method writes as results.
     *
     * @return the description of the results.
     */
    String resultsDescription() default "";
}
