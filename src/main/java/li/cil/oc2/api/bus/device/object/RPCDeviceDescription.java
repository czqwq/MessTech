/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Names and documents the high-level API of a class carrying {@link Callback} methods. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface RPCDeviceDescription {

    /** Defaults to the class name converted to snake case, with a trailing Device suffix removed. */
    String typeName() default "";

    String description() default "";
}
