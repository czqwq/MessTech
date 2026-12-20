/* SPDX-License-Identifier: MIT */

/**
 * OC2 mid-level device API for Z80 and RISC-V guests.
 *
 * <p>
 * Register the same callback object used by {@link li.cil.oc2.rpc.RpcDevice} and mark its public
 * methods with {@link li.cil.oc2.io.IOCallback}. Use the original short name from the guest's
 * device table in {@link li.cil.oc2.io.IODeviceDescription}. The name and group UUID identify the
 * endpoint across rescans. Only methods that can run entirely without game state may opt out
 * of main-thread synchronization. Event producers implement {@link li.cil.oc2.io.IOEventSource}.
 *
 * <p>
 * Z80 software discovers class 0x80 on SEDBUS at port 0xE0. The RISC-V device tree advertises
 * {@code oc2,mlapi} with its local SEDBUS enumerator at offset 0x10. The enumerator's attribute
 * byte selects the endpoint. Registers are byte-wide and multi-byte data is little endian.
 *
 * <ul>
 * <li>Write the endpoint index to register 0 and the function code to register 1.</li>
 * <li>Push up to 256 argument bytes to register 2. Write 1 to register 3 to execute or 0 to abort.</li>
 * <li>Read register 3. Bit 0 means busy, bit 1 means another result byte is available and bit 7
 * means register 2 holds an error code. Read result bytes from register 2.</li>
 * <li>Write register 4 to enable events with bit 0 and interrupts with bit 1. Read bit 7 for a
 * pending event and bit 6 for overflow. A write acknowledges overflow.</li>
 * <li>Read four bytes from register 5 for each event, in order of device index, event code, low
 * payload byte and high payload byte. An empty queue returns 0xFF in place of the index.</li>
 * </ul>
 */
package li.cil.oc2.io;
