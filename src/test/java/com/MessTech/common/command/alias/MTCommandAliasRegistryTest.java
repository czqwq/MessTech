package com.MessTech.common.command.alias;

import static com.MessTech.common.command.alias.MTCommandAliasRegistry.dispatch;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.command.CommandException;

import org.junit.Test;

public class MTCommandAliasRegistryTest {

    @Test
    public void cyclesAreStoppedAndTheNextCommandStartsClean() {
        assertThrows(CommandException.class, () -> dispatch("a", () -> dispatch("a", () -> fail())));
        assertThrows(
            CommandException.class,
            () -> dispatch("a", () -> dispatch("b", () -> dispatch("a", () -> fail()))));
        AtomicInteger calls = new AtomicInteger();
        dispatch("a", () -> dispatch("b", calls::incrementAndGet));
        assertEquals(1, calls.get());
    }

    @Test
    public void depthLimitAndFailuresDoNotLeakIntoTheNextChain() {
        chain(16);
        assertThrows(CommandException.class, () -> chain(17));
        assertThrows(
            IllegalStateException.class,
            () -> dispatch("first", () -> { throw new IllegalStateException(); }));
        dispatch("first", () -> chain(15));
    }

    private static void chain(int remaining) {
        if (remaining > 0) dispatch("root " + remaining, () -> chain(remaining - 1));
    }
}
