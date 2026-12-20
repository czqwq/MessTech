/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import java.util.concurrent.Callable;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import li.cil.oc.Settings;
import li.cil.oc.api.Driver;
import li.cil.oc.api.driver.Item;
import li.cil.oc.api.driver.item.Slot;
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
 * Hosts the original OC item drivers. Their nodes are visible only to their immediate neighbour, so a connection
 * to an OC computer containing these cards does not make the cards available to this machine.
 */
public final class ComputronicsRack implements EnvironmentHost {

    private static final int FIRST_SLOT = 10;

    private final MachineHost host;
    private final Node computer;
    private final Card[] cards = new Card[4];
    private final ItemStack[] seen = new ItemStack[cards.length];
    private boolean running;

    public ComputronicsRack(MachineHost host, Node computer) {
        this.host = host;
        this.computer = computer;
    }

    public void tick() {
        if (host.robot() || world().isRemote) return;
        if (!Config.allowOCComponents || computer.network() == null) {
            remove();
            return;
        }

        detachMissing();
        for (int i = 0; i < cards.length; i++) {
            ItemStack stack = host.hardware()
                .getStackInSlot(FIRST_SLOT + i);
            try {
                // Remember unsuccessful mounts, too. Don't recreate a broken driver every tick.
                if (stack != seen[i]) {
                    seen[i] = stack;
                    if (ComputronicsCards.accepts(stack)) cards[i] = mount(stack);
                }
                if (cards[i] != null && cards[i].environment.canUpdate()) cards[i].environment.update();
            } catch (Exception | LinkageError error) {
                detach(i);
                OC2.LOG.warn("Could not run a Computronics card in slot {}", FIRST_SLOT + i + 1, error);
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
                .getStackInSlot(FIRST_SLOT + i);
            if (stack != seen[i] || cards[i] != null && !cards[i].connected()) {
                detach(i);
                seen[i] = null;
            }
        }
    }

    /** Only actual locally installed cards can borrow RF. Remote components may share the same type name. */
    public <T> T withPower(Component component, String method, Callable<T> action) throws Exception {
        if (Config.useEnergy && host.energyCapacity() > 0
            && component instanceof Connector connector
            && CardPower.consumes(component.name(), method)) {
            for (int i = 0; i < cards.length; i++) {
                Card card = cards[i];
                if (card == null || card.component != component) continue;
                if (host.hardware()
                    .getStackInSlot(FIRST_SLOT + i) != card.stack || !card.connected()) {
                    throw new IllegalStateException("Card disconnected");
                }
                if (!Settings.get()
                    .ignorePower()) {
                    return CardPower.call(
                        host,
                        connector,
                        Settings.get()
                            .ratioRedstoneFlux(),
                        action);
                }
            }
        }
        return action.call();
    }

    private Card mount(ItemStack stack) throws ReflectiveOperationException {
        Item driver = Driver.driverFor(stack, getClass());
        if (driver == null || !Slot.Card.equals(driver.slot(stack)) || !enabled(stack)) return null;
        ManagedEnvironment environment = driver.createEnvironment(stack, this);
        if (environment == null || !(environment.node() instanceof Component component)
            || component.network() != null
            || component == computer
            || !ComputronicsCards.component(stack.getItemDamage())
                .equals(component.name()))
            return null;
        Card card = new Card(stack, environment, component);
        try {
            card.transition(LifecycleState.Constructing);
            NBTTagCompound data = driver.dataTag(stack);
            if (data != null) environment.load((NBTTagCompound) data.copy());
            if (component instanceof Connector connector && Config.useEnergy
                && !Settings.get()
                    .ignorePower()) {
                connector.setLocalBufferSize(
                    CardPower.capacity(
                        host.energyCapacity(),
                        Settings.get()
                            .ratioRedstoneFlux()));
            }
            if (component.visibility() == Visibility.Network) component.setVisibility(Visibility.Neighbors);
            card.transition(LifecycleState.Initializing);
            computer.connect(component);
            card.transition(LifecycleState.Initialized);
            card.save();
            markChanged();
            return card;
        } catch (RuntimeException | LinkageError error) {
            card.close();
            throw error;
        }
    }

    // Computronics registers all metadata variants on one item, even if an individual card is disabled.
    // Its public OC item driver provides no flag for this. Read the setting once, before creating the driver.
    private static boolean enabled(ItemStack stack) throws ReflectiveOperationException {
        String field = switch (stack.getItemDamage()) {
            case 3 -> "OC_CARD_FX";
            case 5 -> "OC_CARD_BEEP";
            case 8 -> "OC_CARD_NOISE";
            case 9 -> "OC_CARD_SOUND";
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
                return FIRST_SLOT + i + 1;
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

    @Override
    public void markChanged() {
        host.changed();
    }

    private final class Card {

        private final ItemStack stack;
        private final ManagedEnvironment environment;
        private final Component component;

        private Card(ItemStack stack, ManagedEnvironment environment, Component component) {
            this.stack = stack;
            this.environment = environment;
            this.component = component;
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
                // Use a fresh tag: processed instruction queues must disappear from the saved item.
                NBTTagCompound data = new NBTTagCompound();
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
