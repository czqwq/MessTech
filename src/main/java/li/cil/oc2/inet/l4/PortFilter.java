/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l4;

/** Only explicitly listed public destinations may be used for web and DNS traffic. */
public final class PortFilter {

    private PortFilter() {}

    public static boolean allowsUdp(short port) {
        return port == 53;
    }

    public static boolean allowsTcp(short port) {
        return port == 53 || port == 80 || port == 443;
    }
}
