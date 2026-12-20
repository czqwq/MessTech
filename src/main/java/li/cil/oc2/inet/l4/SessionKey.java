/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l4;

import li.cil.oc2.inet.util.InternetUtils;

public interface SessionKey {

    int destinationIpAddress();

    short destinationPort();

    record Datagram(int sourceIpAddress, short sourcePort, int destinationIpAddress, short destinationPort)
        implements SessionKey {

        @Override
        public String toString() {
            final StringBuilder builder = new StringBuilder("udp ");
            InternetUtils.socketAddressToString(builder, sourceIpAddress, sourcePort);
            builder.append(" -> ");
            InternetUtils.socketAddressToString(builder, destinationIpAddress, destinationPort);
            return builder.toString();
        }
    }

    record Stream(int sourceIpAddress, short sourcePort, int destinationIpAddress, short destinationPort)
        implements SessionKey {

        @Override
        public String toString() {
            final StringBuilder builder = new StringBuilder("tcp ");
            InternetUtils.socketAddressToString(builder, sourceIpAddress, sourcePort);
            builder.append(" -> ");
            InternetUtils.socketAddressToString(builder, destinationIpAddress, destinationPort);
            return builder.toString();
        }
    }
}
