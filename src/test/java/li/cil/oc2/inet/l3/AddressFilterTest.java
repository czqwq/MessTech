/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l3;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import li.cil.oc2.inet.l4.PortFilter;
import li.cil.oc2.inet.util.AddressParseException;
import li.cil.oc2.inet.util.InternetUtils;

public class AddressFilterTest {

    @Test
    public void acceptsOnlyExplicitUnambiguousIpv4Literals() throws AddressParseException {
        for (String invalid : Arrays.asList(
            "",
            "*",
            "localhost",
            "1.2.3",
            "1.2.3.256",
            "1.2.-1.4",
            "1.02.3.4",
            "1.+2.3.4",
            "1.2.3.4/24",
            "1.2.3.4:80",
            "::1")) {
            assertThrows(AddressParseException.class, () -> InternetUtils.parseIpv4Address(invalid));
            assertFalse(new AddressFilter(Collections.singleton(invalid)).hasCandidates());
        }
        assertFalse(new AddressFilter(Collections.emptyList()).hasCandidates());
        assertEquals(0xC0A800FE, InternetUtils.parseIpv4Address("192.168.0.254"));
        assertEquals("192.168.0.254", InternetUtils.ipv4AddressToString(0xC0A800FE));
    }

    @Test
    public void serverCannotAccidentallyAllowPrivateAndSpecialNetworks() {
        AddressFilter denied = new AddressFilter(
            Arrays.asList(
                "0.0.0.0",
                "10.1.1.1",
                "127.0.0.1",
                "100.64.0.5",
                "100.127.255.255",
                "169.254.169.254",
                "168.63.129.16",
                "172.16.0.1",
                "172.31.255.255",
                "192.168.0.1",
                "192.0.0.5",
                "192.0.2.1",
                "192.88.99.1",
                "198.18.1.2",
                "198.19.1.2",
                "198.51.100.1",
                "203.0.113.1",
                "224.0.0.1",
                "255.255.255.255"));
        assertFalse(denied.hasCandidates());
        assertTrue(AddressFilter.isGuestAddress(0xC0A800FE));
        assertTrue(AddressFilter.isGuestAddress(0xAC100001));
        assertFalse(AddressFilter.isGuestAddress(0x08080808));
    }

    @Test
    public void privateAndPublicInterfaceChangesFailClosed() {
        AddressFilter filter = new AddressFilter(Collections.singleton("8.8.8.8"));
        assertTrue(filter.hasCandidates());
        assertFalse(filter.hasDestinations());
        filter.excludeLocalNetworks(Collections.singletonList(new AddressFilter.Subnet(0xC0A80001, 24)));
        assertTrue(filter.isAllowed(0x08080808));
        assertFalse(filter.isAllowed(0x08080809));
        filter.excludeLocalNetworks(Collections.singletonList(new AddressFilter.Subnet(0x08080801, 24)));
        assertFalse(filter.isAllowed(0x08080808));
        filter.excludeLocalNetworks(Collections.singletonList(new AddressFilter.Subnet(0x08080808, 32)));
        assertFalse(filter.hasDestinations());
        filter.excludeLocalNetworks(Collections.singletonList(new AddressFilter.Subnet(0, 0)));
        assertFalse(filter.hasDestinations());
        filter.excludeLocalNetworks(Collections.emptyList());
        assertFalse(filter.hasDestinations());
    }

    @Test
    public void restrictsBothTransportProtocols() {
        for (int port = 0; port <= 65535; ++port) {
            assertEquals(port == 53, PortFilter.allowsUdp((short) port));
            assertEquals(port == 53 || port == 80 || port == 443, PortFilter.allowsTcp((short) port));
        }
    }
}
