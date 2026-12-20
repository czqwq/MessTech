/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.riscv;

import javax.annotation.Nullable;

import li.cil.sedna.api.debug.CPUDebugInterface;
import li.cil.sedna.api.device.InterruptController;
import li.cil.sedna.api.device.Resettable;
import li.cil.sedna.api.device.Steppable;
import li.cil.sedna.api.device.rtc.RealTimeCounter;
import li.cil.sedna.api.memory.MemoryMap;

public interface R5CPU extends Steppable, Resettable, RealTimeCounter, InterruptController {

    static R5CPU create(final MemoryMap physicalMemory, @Nullable final RealTimeCounter rtc) {
        return new R5CPUImpl(physicalMemory, rtc);
    }

    static R5CPU create(final MemoryMap physicalMemory) {
        return create(physicalMemory, null);
    }

    long getISA();

    void setXLEN(int value);

    void reset(boolean hard, long pc);

    void invalidateCaches();

    void setFrequency(int value);

    long getInstructionsRetired();

    boolean isHalted();

    long[] getGeneralRegisters();

    CPUDebugInterface getDebugInterface();
}
