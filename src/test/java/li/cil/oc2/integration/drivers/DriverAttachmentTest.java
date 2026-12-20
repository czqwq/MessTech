/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.drivers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.EnumMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.Environment;
import li.cil.oc.api.network.Message;
import li.cil.oc.api.network.Network;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.SidedComponent;
import li.cil.oc.api.network.SidedEnvironment;
import li.cil.oc.api.network.Visibility;
import li.cil.oc.api.prefab.ManagedEnvironment;

/** Uses the OC API and real MC NBT, with a recording network in place of the running server's OC graph. */
public class DriverAttachmentTest {

    private static final DriverTarget PORT = new DriverTarget(12, 72, -8, ForgeDirection.WEST, UUID.randomUUID());
    private static final String BLOCK = "test:machine";

    @Test
    public void updatesAndDisconnectsOnlyItsOwnComponent() {
        Fixture driver = new Fixture();
        DriverAttachment link = driver.mount(null);
        assertTrue(link.connected(driver.computer));
        assertEquals(Visibility.Neighbors, driver.visibility);
        link.tick();
        assertEquals(1, driver.updates);
        assertEquals(Visibility.Neighbors, driver.visibility);
        link.close();
        link.close();
        link.tick();
        assertFalse(link.connected(driver.computer));
        assertEquals(1, driver.removals);
        assertEquals(1, driver.updates);
    }

    @Test
    public void hiddenAndPassiveDriversStayHiddenAndPassive() {
        Fixture driver = new Fixture();
        driver.visibility = Visibility.None;
        driver.updating = false;
        DriverAttachment link = driver.mount(null);
        link.tick();
        assertEquals(Visibility.None, driver.visibility);
        assertEquals(0, driver.updates);
        link.close();
    }

    @Test
    public void connectAndUpdateCannotPublishAnInitiallyHiddenComponent() {
        Fixture driver = new Fixture();
        driver.visibility = Visibility.None;
        driver.publishOnConnect = true;
        DriverAttachment link = driver.mount(null);
        assertEquals(Visibility.None, driver.visibility);
        link.tick();
        assertEquals(Visibility.None, driver.visibility);
        assertEquals(1, driver.updates);
        link.close();
    }

    @Test
    public void noOpConnectionDoesNotLeaveARegisteredDriver() {
        Fixture driver = new Fixture();
        driver.ignoreConnect = true;
        assertNull(driver.mount(null));
        assertEquals(1, driver.removals);
        assertFalse(driver.connected);
    }

    @Test
    public void neverAdoptsAnExistingTileNode() {
        Fixture tile = new Fixture();
        tile.connected = true;
        assertNull(tile.mount(null));
        assertEquals(0, tile.removals);
        assertEquals(Visibility.Network, tile.visibility);
    }

    @Test
    public void failedConnectionRollsBack() {
        Fixture driver = new Fixture();
        driver.failConnect = true;
        assertThrows(IllegalStateException.class, () -> driver.mount(null));
        assertFalse(driver.connected);
        assertEquals(1, driver.removals);
    }

    @Test
    public void restoresOnlySamePortBlockAndDriverBeforeConnecting() {
        Fixture original = new Fixture();
        original.value = 42;
        DriverAttachment first = original.mount(null);
        NBTTagCompound data = first.save();
        first.close();
        Fixture restored = new Fixture();
        restored.mount(data)
            .close();
        assertEquals(42, restored.valueAtConnect);
        for (String field : new String[] { "type", "id", "block", "side", "x", "y", "z" }) {
            NBTTagCompound changed = (NBTTagCompound) data.copy();
            changed.removeTag(field);
            Fixture replacement = new Fixture();
            replacement.mount(changed)
                .close();
            assertEquals(field, 0, replacement.valueAtConnect);
        }
    }

    @Test
    public void multipartBlockIsSkippedOnlyOnTheFaceWithAnExistingNode() {
        Fixture fixture = new Fixture();
        SidedEnvironmentTile cable = new SidedEnvironmentTile(fixture.node());
        assertTrue(NativeDrivers.hasNativeNode(cable, PORT));
        DriverTarget other = new DriverTarget(PORT.x(), PORT.y(), PORT.z(), ForgeDirection.EAST, UUID.randomUUID());
        assertFalse(NativeDrivers.hasNativeNode(cable, other));
        SimpleTile simple = new SimpleTile(fixture.node());
        assertTrue(NativeDrivers.hasNativeNode(simple, PORT));
        assertFalse(NativeDrivers.hasNativeNode(simple, other));
        assertFalse(NativeDrivers.hasNativeNode(null, PORT));
    }

    @Test
    public void replacedMetaTileInvalidatesOldComponentEvenWithEqualNames() {
        AtomicReference<Object> machine = new AtomicReference<>(new String("gt_machine"));
        DriverContents captured = DriverContents.metaTile(machine::get);
        assertTrue(captured.current());
        machine.set(new String("gt_machine"));
        assertFalse(captured.current());
        DriverContents replacement = DriverContents.metaTile(machine::get);
        machine.set(null);
        assertFalse(replacement.current());
    }

    @Test
    public void replacedRemovedAndAddedPartsInvalidateMultipartDrivers() {
        EnumMap<ForgeDirection, Object> cable = new EnumMap<>(ForgeDirection.class);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            DriverContents empty = DriverContents.parts(cable::get);
            assertTrue(empty.current());
            cable.put(side, new Object());
            assertFalse(empty.current());
            DriverContents initial = DriverContents.parts(cable::get);
            assertTrue(initial.current());
            cable.put(side, new Object());
            assertFalse(initial.current());
            DriverContents replacement = DriverContents.parts(cable::get);
            cable.remove(side);
            assertFalse(replacement.current());
        }
    }

    private static final class SidedEnvironmentTile extends TileEntity implements SidedEnvironment {

        private final Node part;

        SidedEnvironmentTile(Node part) {
            this.part = part;
        }

        @Override
        public Node sidedNode(ForgeDirection side) {
            return side == ForgeDirection.WEST ? part : null;
        }

        @Override
        public boolean canConnect(ForgeDirection side) {
            return sidedNode(side) != null;
        }
    }

    private static final class SimpleTile extends TileEntity implements Environment, SidedComponent {

        private final Node part;

        SimpleTile(Node part) {
            this.part = part;
        }

        @Override
        public Node node() {
            return part;
        }

        @Override
        public boolean canConnectNode(ForgeDirection side) {
            return side == ForgeDirection.WEST;
        }

        @Override
        public void onConnect(Node node) {}

        @Override
        public void onDisconnect(Node node) {}

        @Override
        public void onMessage(Message message) {}
    }

    private static <T> T recording(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
    }

    private static final class Fixture extends ManagedEnvironment {

        private Visibility visibility = Visibility.Network;
        private boolean connected;
        private boolean failConnect;
        private boolean ignoreConnect;
        private boolean publishOnConnect;
        private boolean updating = true;
        private int updates;
        private int removals;
        private int value;
        private int valueAtConnect;
        private final Network network = recording(
            Network.class,
            (proxy, method, args) -> { throw new AssertionError(method); });
        private final Node computer = recording(Node.class, (proxy, method, args) -> switch (method.getName()) {
            case "network" -> network;
            case "connect" -> {
                assertTrue(args[0] == node());
                connected = !ignoreConnect;
                if (publishOnConnect) visibility = Visibility.Network;
                valueAtConnect = value;
                if (failConnect) throw new IllegalStateException("driver connect rejected");
                yield null;
            }
            default -> throw new AssertionError(method);
        });

        Fixture() {
            setNode(recording(Component.class, (proxy, method, args) -> switch (method.getName()) {
                case "network" -> connected ? network : null;
                case "isNeighborOf" -> connected && args[0] == computer;
                case "visibility" -> visibility;
                case "setVisibility" -> {
                    visibility = (Visibility) args[0];
                    yield null;
                }
                case "remove" -> {
                    connected = false;
                    removals++;
                    yield null;
                }
                default -> throw new AssertionError(method);
            }));
        }

        DriverAttachment mount(NBTTagCompound saved) {
            return DriverAttachment.attach(PORT, BLOCK, computer, this, saved);
        }

        @Override
        public boolean canUpdate() {
            return updating;
        }

        @Override
        public void update() {
            updates++;
            visibility = Visibility.Network;
        }

        @Override
        public void save(NBTTagCompound tag) {
            tag.setInteger("state", value);
        }

        @Override
        public void load(NBTTagCompound tag) {
            assertFalse(connected);
            value = tag.getInteger("state");
        }
    }
}
