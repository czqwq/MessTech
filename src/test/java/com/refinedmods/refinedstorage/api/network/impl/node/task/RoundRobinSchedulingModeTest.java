package com.refinedmods.refinedstorage.api.network.impl.node.task;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.network.node.SchedulingMode.ScheduledTask;

public class RoundRobinSchedulingModeTest {

    private final AtomicInteger notifications = new AtomicInteger();
    private final List<Integer> visits = new ArrayList<>();

    private RoundRobinSchedulingMode scheduler(int index) {
        return new RoundRobinSchedulingMode(new RoundRobinSchedulingMode.State(notifications::incrementAndGet, index));
    }

    private ScheduledTask task(int slot, boolean available) {
        return () -> {
            visits.add(slot);
            return available;
        };
    }

    @Test
    public void resumesAfterActualSuccessAndWrapsWithinTheSameTick() {
        RoundRobinSchedulingMode scheduler = scheduler(0);
        List<ScheduledTask> tasks = Arrays.asList(task(0, false), task(1, true), task(2, true), task(3, false));
        scheduler.execute(tasks);
        assertEquals(2, scheduler.getIndex());
        scheduler.execute(tasks);
        assertEquals(3, scheduler.getIndex());
        scheduler.execute(tasks);
        assertEquals(2, scheduler.getIndex());
        assertEquals(Arrays.asList(0, 1, 2, 3, 0, 1), visits);
        assertEquals(3, notifications.get());
    }

    @Test
    public void unavailableListIsVisitedOnceAndDoesNotDirtyAnUnchangedCursor() {
        RoundRobinSchedulingMode scheduler = scheduler(1);
        scheduler.execute(Arrays.asList(task(0, false), task(1, false), task(2, false)));
        assertEquals(Arrays.asList(1, 2, 0), visits);
        assertEquals(1, scheduler.getIndex());
        assertEquals(0, notifications.get());
    }

    @Test
    public void normalizesStaleCursorsAndHandlesFiltersClearedDuringTransfer() {
        RoundRobinSchedulingMode scheduler = scheduler(-1);
        scheduler.execute(Arrays.asList(task(0, false), task(1, false)));
        assertEquals(Arrays.asList(1, 0), visits);
        scheduler.execute(Collections.emptyList());
        assertEquals(0, scheduler.getIndex());
        List<ScheduledTask> tasks = new ArrayList<>();
        tasks.add(() -> {
            tasks.clear();
            return false;
        });
        tasks.add(task(2, true));
        scheduler.execute(tasks);
        assertEquals(Arrays.asList(1, 0), visits);
        assertEquals(0, scheduler.getIndex());
        scheduler = scheduler(15);
        scheduler.execute(Collections.singletonList(task(3, true)));
        assertEquals(0, scheduler.getIndex());
        assertEquals(Arrays.asList(1, 0, 3), visits);
    }
}
