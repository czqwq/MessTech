/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.object;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** The short name used by the MLAPI enumerator for a class carrying {@link IOCallback} methods. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface IODeviceDescription {

    int MAX_NAME_LENGTH = 6;

    /** One to six printable ASCII characters. */
    String name();

    String description() default "";
}
