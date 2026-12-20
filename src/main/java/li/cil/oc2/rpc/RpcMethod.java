/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Exposes a public instance method to the high-level guest bus. The first parameter can be a
 * {@link RpcContext}. All callbacks run on the server thread and must not block.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface RpcMethod {

    /** The guest method name. Defaults to the Java method name. */
    String value() default "";

    /** Optional guest parameter names, excluding the injected context. */
    String[] parameters() default {};

    /** Fixed cost charged once after matching a signature, immediately before dispatch. */
    int energy() default 0;

    String description() default "";

    String returnValueDescription() default "";
}
