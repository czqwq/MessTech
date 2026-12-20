/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l3;

import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import li.cil.oc2.inet.util.AddressParseException;
import li.cil.oc2.inet.util.InternetUtils;

/**
 * Outbound destinations are an intersection of explicit public IPv4 literals and non-local networks.
 * The worker uses the same integer at the policy check and the socket, without performing host lookups.
 */
public final class AddressFilter {

    private final Set<Integer> configured = new HashSet<>();
    private volatile Set<Integer> permitted = Collections.emptySet();
    private boolean checkedThisTick;

    public AddressFilter(Collection<String> entries) {
        for (String entry : entries) {
            if (entry == null) continue;
            try {
                int address = InternetUtils.parseIpv4Address(entry.trim());
                if (isPublicAddress(address)) configured.add(address);
            } catch (AddressParseException ignored) {
                // A malformed entry can never widen the allow list.
            }
        }
    }

    public boolean hasCandidates() {
        return !configured.isEmpty();
    }

    public boolean hasDestinations() {
        return !permitted.isEmpty();
    }

    public boolean isAllowed(int address) {
        return permitted.contains(address);
    }

    public void beginTick() {
        checkedThisTick = false;
    }

    /** Re-check local networks at the first new session of a tick, shared across every adapter. */
    public boolean permitsNewSession(int address) {
        if (!isAllowed(address)) return false;
        if (!checkedThisTick) {
            try {
                refresh();
            } catch (SocketException | SecurityException unavailable) {
                return false;
            }
        }
        return isAllowed(address);
    }

    // Called on the internet worker before the first frame and periodically while running.
    public void refresh() throws SocketException {
        checkedThisTick = true;
        permitted = Collections.emptySet();
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces == null) return;
        List<Subnet> local = new ArrayList<>();
        while (interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            for (InterfaceAddress binding : network.getInterfaceAddresses()) {
                if (binding.getAddress() instanceof Inet4Address address) {
                    int prefix = binding.getNetworkPrefixLength();
                    if (prefix < 0 || prefix > 32) throw new SocketException("Unknown local IPv4 subnet");
                    local.add(new Subnet(InternetUtils.javaInetAddressToIpAddress(address), prefix));
                }
            }
        }
        excludeLocalNetworks(local);
    }

    void excludeLocalNetworks(List<Subnet> local) {
        if (local.isEmpty()) {
            permitted = Collections.emptySet();
            return;
        }
        Set<Integer> filtered = new HashSet<>(configured);
        for (Subnet subnet : local) filtered.removeIf(subnet::contains);
        permitted = filtered;
    }

    record Subnet(int base, int prefix) {

        boolean contains(int address) {
            return prefix == 0 || (base >>> (32 - prefix)) == (address >>> (32 - prefix));
        }
    }

    public static boolean isGuestAddress(int ip) {
        return (ip >>> 24) == 10 || (ip >>> 20) == 0xAC1 || (ip >>> 16) == 0xC0A8;
    }

    static boolean isPublicAddress(int ip) {
        int first = ip >>> 24;
        if (first == 0 || first == 127 || first >= 224 || isGuestAddress(ip)) return false;
        int network = ip >>> 8;
        return (ip >>> 22) != 0x191 // Carrier-grade NAT.
            && (ip >>> 16) != 0xA9FE // Link-local, including instance metadata.
            && ip != 0xA83F8110 // Azure platform virtual address.
            && network != 0xC00000 // Protocol assignments.
            && network != 0xC00002
            && network != 0xC63364
            && network != 0xCB0071 // Documentation ranges.
            && network != 0xC05863 // 6to4 relay anycast.
            && (ip >>> 17) != 0x6309; // Benchmark networks.
    }
}
