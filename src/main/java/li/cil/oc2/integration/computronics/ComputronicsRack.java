/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import java.util.concurrent.Callable;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc.Settings;
import li.cil.oc.api.Driver;
import li.cil.oc.api.driver.Item;
import li.cil.oc.api.driver.item.Slot;
import li.cil.oc.api.internal.Rotatable;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.Connector;
import li.cil.oc.api.network.EnvironmentHost;
import li.cil.oc.api.network.ManagedEnvironment;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.Visibility;
import li.cil.oc.api.util.Lifecycle;
import li.cil.oc.api.util.Lifecycle.LifecycleState;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;

/**
 * Hosts the original OC item drivers in a case or a robot. The latter uses a private network for upgrades.
 * Only the adjacent host sees these components, even when two cases share the same OC network.
 */
public final class ComputronicsRack implements EnvironmentHost, Rotatable {

    private final MachineHost host;
    private final Node computer;
    private final int firstSlot;
    private final Card[] cards = new Card[4];
    private final ItemStack[] seen = new ItemStack[cards.length];
    private boolean running;

    public ComputronicsRack(MachineHost host, Node computer) {
        this.host = host;
        this.computer = computer;
        firstSlot = host.robot() ? 8 : 10;
    }

    public void tick() {
        if (world().isRemote) return;
        if (!Config.allowOCComponents || computer.network() == null) {
            remove();
            return;
        }

        detachMissing();
        for (int i = 0; i < cards.length; i++) {
            ItemStack stack = host.hardware()
                .getStackInSlot(firstSlot + i);
            // A stack can be emptied in place by an inventory operation before its slot is cleared.
            if (stack == null || stack.stackSize != 1) continue;
            try {
                // Remember unsuccessful mounts, too. Don't recreate a broken driver every tick.
                if (stack != seen[i]) {
                    seen[i] = stack;
                    if (host.robot() ? ComputronicsCards.acceptsUpgrade(stack) : ComputronicsCards.accepts(stack)) {
                        cards[i] = mount(stack);
                        if (cards[i] != null && cards[i].meta == ComputronicsCards.COLORFUL) syncColor();
                    }
                }
                if (cards[i] != null && cards[i].environment.canUpdate()) cards[i].environment.update();
            } catch (Exception | LinkageError error) {
                detach(i);
                OC2.LOG.warn("Could not run a Computronics component in slot {}", firstSlot + i + 1, error);
            }
        }
        boolean powered = host.machine()
            .isRunning()
            || host.machine()
                .isStarting();
        if (running && !powered) save();
        running = powered;
    }

    /** A single inventory operation can move the same stack between slots before the next tick. */
    public void detachMissing() {
        for (int i = 0; i < cards.length; i++) {
            if (seen[i] == null) continue;
            ItemStack stack = host.hardware()
                .getStackInSlot(firstSlot + i);
            if (stack != seen[i] || cards[i] != null && (!cards[i].matches(stack) || !cards[i].connected())) {
                detach(i);
                seen[i] = null;
            }
        }
    }

    /** Only actual locally installed cards can borrow RF. Remote components may share the same type name. */
    public <T> T withPower(Component component, String method, Callable<T> action) throws Exception {
        return withPower(component, method, null, action);
    }

    public <T> T withPower(Component component, String method, Object[] args, Callable<T> action) throws Exception {
        for (int i = 0; i < cards.length; i++) {
            Card card = cards[i];
            if (card == null || card.component != component) continue;
            if (!card.matches(
                host.hardware()
                    .getStackInSlot(firstSlot + i))
                || !card.connected()) {
                throw new IllegalStateException("Card disconnected");
            }
            T result = invokeLocal(component, method, action);
            if (card.meta == ComputronicsCards.COLORFUL && CardPower.consumes("colors", method)
                && result instanceof Object[]values
                && values.length > 0
                && Boolean.TRUE.equals(values[0])) {
                // Save after returning unspent RF, so a temporary power offer cannot be serialized onto the item.
                card.save();
                syncColor();
                markChanged();
            }
            if (card.settings != null && card.settings.update(method, args, result)) markChanged();
            return result;
        }
        return action.call();
    }

    private <T> T invokeLocal(Component component, String method, Callable<T> action) throws Exception {
        if (component instanceof Connector connector && CardPower.consumes(component.name(), method)
            && !Settings.get()
                .ignorePower()) {
            double ratio = Settings.get()
                .ratioRedstoneFlux();
            if (Config.useEnergy && host.energyCapacity() > 0) return CardPower.call(host, connector, ratio, action);
            // A robot's private network has no external power source or consumers.
            if (host.robot()) return CardPower.unmetered(connector, action);
        }
        return action.call();
    }

    private void syncColor() {
        if (!(host instanceof ComputronicsCards.ColorTarget robot)) return;
        // ColorfulUpgradeHandler chooses the largest installed RGB value. A reset upgrade contributes -1.
        int color = -1;
        for (Card card : cards) {
            if (card != null && card.meta == ComputronicsCards.COLORFUL) {
                color = Math.max(color, ComputronicsCards.shellColor(card.stack));
            }
        }
        robot.setShellColor(color);
    }

    private Card mount(ItemStack stack) throws Exception {
        int meta = stack.getItemDamage();
        Item driver;
        if (meta == ComputronicsCards.COLORFUL) {
            // ItemOpenComputers filters this upgrade to OC robots for synchronizeSlot(). Its real factory takes
            // any EnvironmentHost. Only use that registered item itself, on an OC2 robot with equivalent sync.
            if (!host.robot() || !(host instanceof ComputronicsCards.ColorTarget)) return null;
            driver = Driver.driverFor(stack);
            if (driver != stack.getItem()) return null;
        } else driver = Driver.driverFor(stack, getClass());
        String slot = host.robot() ? Slot.Upgrade : Slot.Card;
        if (driver == null || !slot.equals(driver.slot(stack)) || !enabled(stack)) return null;
        String expected = host.robot() ? ComputronicsCards.upgrade(meta) : ComputronicsCards.component(meta);
        ManagedEnvironment environment = driver.createEnvironment(stack, this);
        if (environment == null || !(environment.node() instanceof Component component)
            || component.network() != null
            || component == computer
            || !expected.equals(component.name())) return null;
        Card card = new Card(stack, environment, component);
        try {
            card.transition(LifecycleState.Constructing);
            NBTTagCompound data = driver.dataTag(stack);
            if (data != null) environment.load((NBTTagCompound) data.copy());
            if (component instanceof Connector connector && (Config.useEnergy || host.robot())
                && !Settings.get()
                    .ignorePower()) {
                int capacity = Config.useEnergy && host.energyCapacity() > 0 ? host.energyCapacity() : CardPower.MAX_RF;
                double size = CardPower.capacity(
                    capacity,
                    Settings.get()
                        .ratioRedstoneFlux());
                if (!host.robot() || meta == ComputronicsCards.COLORFUL) connector.setLocalBufferSize(size);
                else if ("radar".equals(component.name())) {
                    connector.setLocalBufferSize(CardPower.radarCapacity(connector.localBufferSize(), size));
                }
            }
            if (component.visibility() == Visibility.Network) component.setVisibility(Visibility.Neighbors);
            card.transition(LifecycleState.Initializing);
            computer.connect(component);
            card.transition(LifecycleState.Initialized);
            if (card.settings != null && data != null) card.settings.restore(component, data);
            card.save();
            markChanged();
            return card;
        } catch (Exception | LinkageError error) {
            card.close();
            throw error;
        }
    }

    // Computronics registers all metadata variants on one item, even if an individual card is disabled.
    // Its public OC item driver provides no flag for this. Read the setting once, before creating the driver.
    private static boolean enabled(ItemStack stack) throws ReflectiveOperationException {
        String field = switch (stack.getItemDamage()) {
            case 0 -> "OC_UPGRADE_CAMERA";
            case 1 -> "OC_UPGRADE_CHATBOX";
            case 2 -> "OC_UPGRADE_RADAR";
            case 3 -> "OC_CARD_FX";
            case 5 -> "OC_CARD_BEEP";
            case ComputronicsCards.COLORFUL -> "OC_UPGRADE_COLORFUL";
            case 8 -> "OC_CARD_NOISE";
            case 9 -> "OC_CARD_SOUND";
            case 14 -> "OC_UPGRADE_SPEECH";
            default -> null;
        };
        if (field == null) return false;
        Class<?> config = Class.forName(
            "pl.asie.computronics.reference.Config",
            false,
            stack.getItem()
                .getClass()
                .getClassLoader());
        return config.getField(field)
            .getBoolean(null);
    }

    /** OC Lua slot numbers start at one. */
    public int slot(String address) {
        for (int i = 0; i < cards.length; i++) {
            Card card = cards[i];
            if (card != null && address != null && address.equals(card.component.address()) && card.connected()) {
                return firstSlot + i + 1;
            }
        }
        return -1;
    }

    /** Called before the enclosing computer serializes its item stacks. */
    public void save() {
        for (Card card : cards) {
            if (card != null) card.save();
        }
    }

    static void saveData(ItemStack stack, NBTTagCompound data) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        NBTTagCompound tag = stack.getTagCompound();
        tag.setTag("oc:data", data);
        if (Content.fitsPacket(stack)) return;
        // A server can configure much larger queues than the 1.7.10 slot packet permits. Never send an item
        // that would disconnect a client opening the case. Keep the node, volume and oscillator settings first.
        data.removeTag("bbuffer");
        data.removeTag("nbuffer");
        if (Content.fitsPacket(stack)) return;
        data.removeTag("process");
        if (!Content.fitsPacket(stack)) tag.removeTag("oc:data");
    }

    public void remove() {
        for (int i = 0; i < cards.length; i++) {
            detach(i);
            seen[i] = null;
        }
        running = false;
    }

    private void detach(int slot) {
        Card card = cards[slot];
        if (card == null) return;
        cards[slot] = null;
        card.save();
        card.close();
        if (card.meta == ComputronicsCards.COLORFUL) syncColor();
    }

    @Override
    public World world() {
        return host.world();
    }

    @Override
    public double xPosition() {
        return host.x() + 0.5;
    }

    @Override
    public double yPosition() {
        return host.y() + 0.5;
    }

    @Override
    public double zPosition() {
        return host.z() + 0.5;
    }

    // RobotUpgradeCamera would otherwise use the yaw of the nearest player, who may not exist.
    @Override
    public ForgeDirection facing() {
        return host.facing();
    }

    @Override
    public ForgeDirection toGlobal(ForgeDirection value) {
        return rotate(value, facing(), ForgeDirection.UP);
    }

    @Override
    public ForgeDirection toLocal(ForgeDirection value) {
        return rotate(value, facing(), ForgeDirection.DOWN);
    }

    private static ForgeDirection rotate(ForgeDirection value, ForgeDirection front, ForgeDirection axis) {
        return switch (front) {
            case NORTH -> value.offsetY == 0 ? value.getOpposite() : value;
            case WEST -> value.getRotation(axis);
            case EAST -> value.getRotation(axis.getOpposite());
            default -> value;
        };
    }

    @Override
    public void markChanged() {
        host.changed();
    }

    private final class Card {

        private final ItemStack stack;
        private final ManagedEnvironment environment;
        private final Component component;
        private final int meta;
        private final UpgradeSettings settings;

        private Card(ItemStack stack, ManagedEnvironment environment, Component component) {
            this.stack = stack;
            this.environment = environment;
            this.component = component;
            meta = stack.getItemDamage();
            settings = UpgradeSettings.forComponent(component.name());
        }

        private boolean matches(ItemStack current) {
            return current == stack && current.stackSize == 1 && current.getItemDamage() == meta;
        }

        private boolean connected() {
            return component.network() != null && component.network() == computer.network()
                && component.isNeighborOf(computer);
        }

        private void transition(LifecycleState state) {
            if (environment instanceof Lifecycle lifecycle) lifecycle.onLifecycleStateChange(state);
        }

        private void save() {
            try {
                if (stack.getItemDamage() != meta) return;
                // Use a fresh tag: processed instruction queues must disappear from the saved item.
                NBTTagCompound data = new NBTTagCompound();
                if (settings != null) settings.write(data);
                environment.save(data);
                saveData(stack, data);
            } catch (Exception | LinkageError error) {
                OC2.LOG.warn("Could not save Computronics card {}", component.name(), error);
            }
        }

        private void close() {
            try {
                if (connected() && component.address() != null) {
                    computer.sendToAddress(component.address(), "computer.stopped");
                }
                transition(LifecycleState.Disposing);
            } catch (Exception | LinkageError error) {
                OC2.LOG.warn("Could not stop Computronics card {}", component.name(), error);
            } finally {
                try {
                    component.remove();
                    transition(LifecycleState.Disposed);
                } catch (Exception | LinkageError error) {
                    OC2.LOG.warn("Could not detach Computronics card {}", component.name(), error);
                }
            }
        }
    }
}
