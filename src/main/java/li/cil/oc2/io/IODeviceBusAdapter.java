/* SPDX-License-Identifier: MIT */

package li.cil.oc2.io;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntPredicate;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.ceres.api.Serialized;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.sedna.api.Interrupt;
import li.cil.sedna.api.Sizes;
import li.cil.sedna.api.device.InterruptSource;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.device.Resettable;
import li.cil.sedna.api.device.bus.DeviceClass;
import li.cil.sedna.api.device.bus.DeviceDescription;
import li.cil.sedna.device.bus.DeviceDescriptionRegistry;
import li.cil.sedna.device.bus.DevicePortRegistry;

/**
 * OC2's byte-wide MLAPI command and event registers. A server-thread invocation is published by a
 * request sequence number, then completed once by tick(). Saving both sequence numbers keeps a
 * request awaiting execution distinct from a completed call whose result the guest has yet to read.
 */
final class IODeviceBusAdapter implements MemoryMappedDevice, InterruptSource, Resettable {

    private static final Logger LOGGER = LogManager.getLogger(IODeviceBusAdapter.class);
    private static final AtomicLong NEXT_LOG = new AtomicLong(System.nanoTime());

    static final int LENGTH = 8;
    static final DeviceClass DEVICE_CLASS = new DeviceClass(DeviceClass.THIRD_PARTY_BASE);

    static {
        DeviceDescriptionRegistry
            .putProvider(IODeviceBusAdapter.class, d -> ((IODeviceBusAdapter) d).getDescriptions());
        DevicePortRegistry.putWidth(IODeviceBusAdapter.class, LENGTH);
    }

    private static final int REG_SELECT = 0;
    private static final int REG_FUNCTION = 1;
    private static final int REG_DATA = 2;
    private static final int REG_STATUS = 3;
    private static final int REG_EVENT_CONTROL = 4;
    private static final int REG_EVENT_DATA = 5;

    private static final int STATUS_BUSY = 0b0000_0001;
    private static final int STATUS_DATA_AVAILABLE = 0b0000_0010;
    private static final int STATUS_ERROR = 0b1000_0000;

    private static final int CONTROL_ABORT = 0x00;

    private static final int ERROR_NONE = 0x00;
    private static final int ERROR_NO_SUCH_DEVICE = 0x01;
    private static final int ERROR_NO_SUCH_FUNCTION = 0x02;
    private static final int ERROR_INVALID_ARGUMENTS = 0x05;
    private static final int ERROR_INTERNAL = 0x06;

    private static final int STATE_IDLE = 0;
    private static final int STATE_ARGUMENTS = 1;
    private static final int STATE_RUNNING = 2;
    private static final int STATE_DONE = 3;

    private static final int BUFFER_SIZE = IOCallback.MAX_DATA_SIZE;

    // The guest owns this state on its worker thread.
    @Serialized
    private int selected;
    @Serialized
    private UUID selectedIdentifier; // track exact device to detect shifts across bus scans
    @Serialized
    private int state;
    @Serialized
    private int functionCode;
    @Serialized
    private int errorCode;
    @Serialized
    private final byte[] arguments = new byte[BUFFER_SIZE];
    @Serialized
    private int argumentCount;
    @Serialized
    private int resultCursor;
    @Serialized
    private boolean isAbandoned;

    @Serialized
    private int sequence;
    @Serialized
    private volatile int requestSequence;
    @Serialized
    private UUID pendingDeviceId;
    @Serialized
    private int pendingFunctionCode;

    // The server thread fills these fields while handling an invocation.
    @Serialized
    private final byte[] results = new byte[BUFFER_SIZE];
    @Serialized
    private int resultCount;
    @Serialized
    private int completionError;

    @Serialized
    private volatile int completedSequence;

    private final transient IntPredicate consumeEnergy;
    private final transient IODeviceRegistry registry = new IODeviceRegistry(this::sendEvent);
    @Serialized
    private final IOEventQueue events = new IOEventQueue(registry);

    IODeviceBusAdapter(final IntPredicate consumeEnergy) {
        this.consumeEnergy = consumeEnergy;
    }

    List<DeviceDescription> getDescriptions() {
        return registry.descriptions();
    }

    Interrupt getInterrupt() {
        return events.getInterrupt();
    }

    Object eventLock() {
        return events;
    }

    void close() {
        registry.close();
        reset();
    }

    @Override
    public void reset() {
        resetTransaction();
        selected = 0;
        selectedIdentifier = null;
        sequence = 0;
        requestSequence = 0;
        completedSequence = 0;
        completionError = ERROR_NONE;
        pendingDeviceId = null;
        pendingFunctionCode = 0;
        events.reset();
    }

    void rebuild(final List<RpcDevice> devices) {
        final IODeviceRegistry.Binding previous = registry.byKey(pendingDeviceId);
        registry.rebuild(devices, events);
        final IODeviceRegistry.Binding current = registry.byKey(pendingDeviceId);
        if (requestSequence != completedSequence && previous != null
            && (current == null || (previous.device()
                .guarded()
                || current.device()
                    .guarded())
                && previous.device()
                    .identity()
                    != current.device()
                        .identity())) {
            pendingDeviceId = null;
        }
    }

    void step() {
        events.step();
    }

    void tick() {
        final int request = requestSequence; // acquire; publishes the staged invocation
        if (request == completedSequence) {
            return;
        }

        resultCount = 0;

        final IODeviceRegistry.Binding device = registry.byKey(pendingDeviceId);
        final IOFunction function = device != null ? device.methods()
            .get(pendingFunctionCode) : null;
        if (device == null) {
            completionError = ERROR_NO_SUCH_DEVICE;
        } else if (function == null) {
            completionError = ERROR_NO_SUCH_FUNCTION;
        } else {
            completionError = invoke(device, function);
        }

        completedSequence = request; // release; publishes the results
    }

    @Override
    public int getLength() {
        return LENGTH;
    }

    @Override
    public int getSupportedSizes() {
        return 1 << Sizes.SIZE_8_LOG2;
    }

    @Override
    public long load(final int offset, final int sizeLog2) {
        observeCompletion();
        return switch (offset) {
            case REG_SELECT -> selected;
            case REG_DATA -> readData();
            case REG_STATUS -> readStatus();
            case REG_EVENT_CONTROL -> events.readControl();
            case REG_EVENT_DATA -> events.readData();
            default -> 0;
        };
    }

    @Override
    public void store(final int offset, final long value, final int sizeLog2) {
        final int data = (int) (value & 0xFF);
        if (offset == REG_EVENT_CONTROL) {
            events.writeControl(data);
            return;
        }

        observeCompletion();

        if (state == STATE_RUNNING && offset != REG_STATUS) {
            return;
        }

        switch (offset) {
            case REG_SELECT -> select(data);
            case REG_FUNCTION -> begin(data);
            case REG_DATA -> writeArgument(data);
            case REG_STATUS -> control(data);
            default -> {}
        }
    }

    @Override
    public Iterable<Interrupt> getInterrupts() {
        return List.of(events.getInterrupt());
    }

    private void observeCompletion() {
        if (state != STATE_RUNNING || completedSequence != requestSequence) { // acquire
            return;
        }

        if (isAbandoned) {
            resetTransaction();
            return;
        }

        errorCode = completionError;
        resultCursor = 0;
        state = STATE_DONE;
    }

    private int readData() {
        if (errorCode != ERROR_NONE) {
            return errorCode;
        }
        if (state == STATE_DONE && resultCursor < resultCount) {
            return results[resultCursor++] & 0xFF;
        }
        return 0;
    }

    private int readStatus() {
        int status = 0;
        if (state == STATE_RUNNING) {
            status |= STATUS_BUSY;
        }
        if (errorCode != ERROR_NONE) {
            status |= STATUS_ERROR;
        } else if (state == STATE_DONE && resultCursor < resultCount) {
            status |= STATUS_DATA_AVAILABLE;
        }
        return status;
    }

    private void select(final int index) {
        resetTransaction();
        selected = index;
        selectedIdentifier = registry.keyAt(index);
    }

    private void begin(final int code) {
        resetTransaction();

        if (code > IOCallback.MAX_CODE) {
            errorCode = ERROR_NO_SUCH_FUNCTION;
            return;
        }

        functionCode = code;
        state = STATE_ARGUMENTS;
    }

    private void writeArgument(final int value) {
        if (state != STATE_ARGUMENTS) {
            errorCode = ERROR_INVALID_ARGUMENTS;
            return;
        }
        if (argumentCount == BUFFER_SIZE) {
            resetTransaction();
            errorCode = ERROR_INVALID_ARGUMENTS;
            return;
        }

        arguments[argumentCount++] = (byte) value;
    }

    private void control(final int value) {
        if (value == CONTROL_ABORT) {
            abort();
        } else {
            execute();
        }
    }

    private void abort() {
        if (state == STATE_RUNNING) {
            isAbandoned = true;
            errorCode = ERROR_NONE;
            return;
        }

        resetTransaction();
    }

    private void execute() {
        if (state == STATE_RUNNING) {
            return;
        }
        if (state != STATE_ARGUMENTS) {
            errorCode = ERROR_NO_SUCH_FUNCTION;
            return;
        }

        final IODeviceRegistry.Binding device = registry.byKey(selectedIdentifier);
        if (device == null) {
            resetTransaction();
            errorCode = ERROR_NO_SUCH_DEVICE;
            return;
        }

        final IOFunction function = device.methods()
            .get(functionCode);
        if (function == null) {
            resetTransaction();
            errorCode = ERROR_NO_SUCH_FUNCTION;
            return;
        }

        // A provider can opt out of callback synchronization, but checking a live face or slot still needs the server.
        if (function.mainThread() || device.device()
            .guarded()) {
            pendingDeviceId = selectedIdentifier;
            pendingFunctionCode = functionCode;
            isAbandoned = false;
            state = STATE_RUNNING;
            sequence++;
            requestSequence = sequence; // release; publishes the arguments
        } else {
            resultCount = 0;
            errorCode = invoke(device, function);
            resultCursor = 0;
            state = STATE_DONE;
        }
    }

    private void resetTransaction() {
        state = STATE_IDLE;
        functionCode = 0;
        errorCode = ERROR_NONE;
        argumentCount = 0;
        resultCursor = 0;
        resultCount = 0;
        isAbandoned = false;
    }

    @SuppressWarnings("removal")
    private int invoke(final IODeviceRegistry.Binding device, final IOFunction function) {
        try {
            if (!device.device()
                .canAccess()) return ERROR_NO_SUCH_DEVICE;
            function.invoke(
                device.target(),
                new ByteArrayInputStream(arguments, 0, argumentCount),
                new ResultStream(),
                consumeEnergy);
            return ERROR_NONE;
        } catch (final EOFException | IllegalArgumentException | IllegalStateException e) {
            resultCount = 0;
            return ERROR_INVALID_ARGUMENTS;
        } catch (final ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (final Throwable e) {
            resultCount = 0;
            final long now = System.nanoTime();
            final long deadline = NEXT_LOG.get();
            if (now - deadline >= 0 && NEXT_LOG.compareAndSet(deadline, now + TimeUnit.MINUTES.toNanos(1))) {
                LOGGER.warn("OC2 MLAPI callback failed for " + device.name(), e);
            }
            return ERROR_INTERNAL;
        }
    }

    private boolean sendEvent(final UUID key, final int code, final int value) {
        return events.enqueue(key, code, value);
    }

    private final class ResultStream extends OutputStream {

        @Override
        public void write(final int b) throws IOException {
            if (resultCount == BUFFER_SIZE) {
                throw new IOException("Device wrote more than " + BUFFER_SIZE + " bytes of results.");
            }
            results[resultCount++] = (byte) b;
        }
    }
}
