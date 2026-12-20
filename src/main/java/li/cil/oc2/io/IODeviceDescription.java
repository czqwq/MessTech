/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the short ASCII name used by the guest's device enumerator.
 * For example, {@code @IODeviceDescription(name = "REDSTN")}.
 *
 * @see IOCallback
 */
@Inherited
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface IODeviceDescription {

    /**
     * The upper bound on a name's length, matching the names the emulator itself uses.
     */
    int MAX_NAME_LENGTH = 6;

    /**
     * The guest-visible name, at most {@link #MAX_NAME_LENGTH} printable ASCII characters.
     *
     * @return the name of the device.
     */
    String name() default "";

    /** Shorthand for {@link #name()}. */
    String value() default "";

    /**
     * Optional documentation of the device's mid-level API as a whole, such as
     * how values are encoded and other conventions shared by its methods.
     * <p>
     * Markdown; {@code \n} separates lines.
     *
     * @return the description of the device.
     */
    String description() default "";
}
