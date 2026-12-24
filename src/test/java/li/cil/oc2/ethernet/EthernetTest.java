/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.serial.SerialFrame;

public class EthernetTest {

    @Test
    public void cardsSharingASideDoNotShadowEachOther() {
        // Same layout as the OC2 serial game test. Both faces are wired to one connector on a hub.
        Segment world = new Segment();
        DeviceTile host = world.place("computer", 0, 64, 0, EAST);
        DeviceTile up = world.place("network_connector", 0, 65, 0, UP);
        DeviceTile east = world.place("network_connector", 1, 64, 0, EAST);
        world.place("network_hub", 4, 64, 2, EAST);
        DeviceTile relay = world.place("network_connector", 4, 65, 2, UP);
        link(up, relay);
        link(east, relay);

        Card nic = new Card(host, 0, side -> true, true);
        Card first = new Card(host, 3, side -> side == UP);
        Card second = new Card(host, 7, side -> side == UP);
        Card third = new Card(host, 11, side -> side != UP);
        try {
            third.send("hi");
            assertEquals("hi", first.received.toString());
            assertEquals("hi", second.received.toString());
            assertEquals("", third.received.toString());
            first.send("a");
            second.send("b");
            assertEquals("ab", third.received.toString());
            assertEquals("hib", first.received.toString());
            assertEquals("hia", second.received.toString());
            assertEquals("hiab", nic.received.toString());

            // A card only hears the other face through a real path, not through its own chassis.
            east.data()
                .removeTag("oc2:links");
            first.send("c");
            assertEquals("hiac", second.received.toString());
            assertEquals("ab", third.received.toString());
            assertEquals("hiabc", nic.received.toString());

            nic.send("!");
            assertEquals("hib!", first.received.toString());
            assertEquals("hiac!", second.received.toString());
            assertEquals("ab!", third.received.toString());
            assertEquals("hiabc", nic.received.toString());
        } finally {
            Ethernet.remove(host, null);
        }
    }

    @Test
    public void connectorSourceDoesNotEchoInARing() {
        Segment world = new Segment();
        DeviceTile a = world.place("network_connector", 0, 65, 0, UP);
        DeviceTile b = world.place("network_connector", 2, 65, 0, UP);
        DeviceTile c = world.place("network_connector", 1, 65, 2, UP);
        link(a, b);
        link(b, c);
        link(c, a);
        Card sender = new Card(a, 1, side -> side == DOWN);
        Card receiver = new Card(b, 2, side -> side == DOWN);
        try {
            sender.send("ping");
            assertEquals("", sender.received.toString());
            assertEquals("ping", receiver.received.toString());
        } finally {
            Ethernet.remove(a, null);
            Ethernet.remove(b, null);
        }
    }

    private static void link(DeviceTile a, DeviceTile b) {
        String id = UUID.randomUUID()
            .toString();
        recordLink(a, b, id);
        recordLink(b, a, id);
    }

    private static void recordLink(DeviceTile a, DeviceTile b, String id) {
        NBTTagList list = a.data()
            .getTagList("oc2:links", 10);
        NBTTagCompound peer = new NBTTagCompound();
        peer.setInteger("x", b.xCoord);
        peer.setInteger("y", b.yCoord);
        peer.setInteger("z", b.zCoord);
        peer.setString("id", id);
        list.appendTag(peer);
        a.data()
            .setTag("oc2:links", list);
    }

    private static final class Card {

        final DeviceTile host;
        final int address;
        final Ethernet.Port port;
        final StringBuilder received = new StringBuilder();

        Card(DeviceTile host, int address, Predicate<ForgeDirection> enabled) {
            this(host, address, enabled, false);
        }

        Card(DeviceTile host, int address, Predicate<ForgeDirection> enabled, boolean nic) {
            this.host = host;
            this.address = address;
            port = new Ethernet.Port(enabled, frame -> {
                SerialFrame serial = SerialFrame.fromEthernetFrame(frame);
                assertNotNull(serial);
                received.append(new String(serial.data(), US_ASCII));
            }, nic);
            Ethernet.bind(host, port);
        }

        void send(String text) {
            SerialFrame frame = new SerialFrame(SerialFrame.macOf(address), 12, text.getBytes(US_ASCII));
            assertTrue(Ethernet.transmit(host, port, frame.toEthernetFrame()));
        }
    }

    private static final class Segment extends World {

        final Map<ChunkPosition, DeviceTile> tiles = new HashMap<>();

        Segment() {
            super(
                null,
                "serial",
                new WorldProviderSurface(),
                new WorldSettings(0, WorldSettings.GameType.SURVIVAL, false, false, WorldType.DEFAULT),
                new Profiler());
        }

        DeviceTile place(String kind, int x, int y, int z, ForgeDirection face) {
            DeviceTile tile = new DeviceTile() {

                @Override
                public String kind() {
                    return kind;
                }

                @Override
                public ForgeDirection facing() {
                    return face;
                }
            };
            tile.setWorldObj(this);
            tile.xCoord = x;
            tile.yCoord = y;
            tile.zCoord = z;
            tiles.put(new ChunkPosition(x, y, z), tile);
            return tile;
        }

        @Override
        public Entity getEntityByID(int id) {
            return null;
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected int func_152379_p() {
            return 0;
        }

        @Override
        protected boolean chunkExists(int x, int z) {
            return x == 0 && z == 0;
        }

        @Override
        public TileEntity getTileEntity(int x, int y, int z) {
            return tiles.get(new ChunkPosition(x, y, z));
        }
    }
}
