/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Exposes a public instance method to the high-level guest bus.
 * Registered devices execute on the server thread, even when synchronization is optional,
 * so that the host can verify current permissions before entering the callback.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Callback {

    boolean synchronize() default true;

    /** Charged after argument and permission checks, immediately before dispatch. */
    int energy() default 0;

    /** Defaults to the Java method name. */
    String name() default "";

    String description() default "";

    String returnValueDescription() default "";
}
