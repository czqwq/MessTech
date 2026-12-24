/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import static li.cil.sedna.evdev.EvdevKeys.KEY_A;
import static li.cil.sedna.evdev.EvdevKeys.KEY_LEFTSHIFT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.junit.Test;

import li.cil.ceres.BinarySerialization;
import li.cil.sedna.device.virtio.VirtIOKeyboardDevice;
import li.cil.sedna.evdev.EvdevKeys;
import li.cil.sedna.memory.SimpleMemoryMap;

public class ProjectorKeyboardTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    private static final class Input implements ProjectorDevices.KeySink {

        private final List<Integer> events = new ArrayList<>();
        private boolean blocked;

        @Override
        public boolean send(int code, boolean down) {
            return !blocked && events.add(down ? code : -code);
        }
    }

    @Test
    public void onlyAdvertisedKeysAreAcceptedAndVirtioReportsBackpressure() {
        for (int code : EvdevKeys.ALL_KEYS) assertTrue(ProjectorDevices.supportsKey(code));
        assertFalse(ProjectorDevices.supportsKey(-1));
        assertFalse(ProjectorDevices.supportsKey(0));
        assertFalse(ProjectorDevices.supportsKey(84));
        assertFalse(ProjectorDevices.supportsKey(Integer.MAX_VALUE));
        VirtIOKeyboardDevice keyboard = new VirtIOKeyboardDevice(new SimpleMemoryMap(), 8);
        for (int i = 0; i < 32; i++) assertTrue(keyboard.trySendKeyEvent(KEY_A, (i & 1) == 0));
        assertFalse(keyboard.trySendKeyEvent(KEY_A, false));
        keyboard.reset();
        assertTrue(keyboard.trySendKeyEvent(KEY_A, false));
    }

    @Test
    public void heldModifiersSurviveOtherPlayersAndDelayedGuestReads() {
        Input input = new Input();
        ProjectorDevices.Keys keys = new ProjectorDevices.Keys(null, input);
        keys.event(FIRST, KEY_LEFTSHIFT, true);
        keys.event(FIRST, KEY_LEFTSHIFT, true);
        keys.event(SECOND, KEY_LEFTSHIFT, true);
        keys.event(FIRST, KEY_LEFTSHIFT, false);
        input.blocked = true;
        keys.event(SECOND, KEY_A, true);
        keys.event(SECOND, KEY_A, false);
        keys.event(SECOND, KEY_LEFTSHIFT, false);
        assertEquals(Arrays.asList(KEY_LEFTSHIFT), input.events);
        input.blocked = false;
        keys.flush();
        keys.flush();
        assertEquals(Arrays.asList(KEY_LEFTSHIFT, KEY_A, -KEY_A, -KEY_LEFTSHIFT), input.events);
    }

    @Test
    public void restoringWithAQueuedReleaseCorrectsTheGuestExactlyOnce() {
        Input input = new Input();
        ProjectorDevices.Keys keys = new ProjectorDevices.Keys(null, input);
        keys.event(FIRST, KEY_LEFTSHIFT, true);
        input.blocked = true;
        keys.event(FIRST, KEY_LEFTSHIFT, false);
        keys.event(FIRST, KEY_A, true);
        Input fresh = new Input();
        ProjectorDevices.Keys restored = new ProjectorDevices.Keys(null, fresh);
        assertSame(restored, BinarySerialization.deserialize(BinarySerialization.serialize(keys), restored));
        restored.flush();
        restored.flush();
        assertEquals(Arrays.asList(-KEY_LEFTSHIFT), fresh.events);
    }

    @Test
    public void prolongedCongestionCannotPermanentlyHoldAnAbandonedModifier() {
        Input input = new Input();
        ProjectorDevices.Keys keys = new ProjectorDevices.Keys(null, input);
        keys.event(FIRST, KEY_LEFTSHIFT, true);
        input.blocked = true;
        for (int i = 0; i < 1000; i++) keys.event(FIRST, KEY_A, (i & 1) == 0);
        keys.event(FIRST, KEY_LEFTSHIFT, false);
        input.blocked = false;
        keys.flush();
        assertTrue(input.events.size() < 1000);
        assertEquals(-KEY_LEFTSHIFT, (int) input.events.get(input.events.size() - 1));
    }
}
