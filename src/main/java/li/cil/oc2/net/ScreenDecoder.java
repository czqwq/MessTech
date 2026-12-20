package li.cil.oc2.net;

import li.cil.oc2.terminal.Terminal;

/** Never apply a partial ANSI stream until its parser state has been restored from an authoritative snapshot. */
final class ScreenDecoder {

    private int next;
    private boolean synced;

    void accept(Terminal terminal, Update frame) {
        if (frame.kind == Update.CHECKPOINT) {
            // Detect a lost final delta even if a program stopped writing after that packet.
            if (frame.sequence != next) synced = false;
            return;
        }
        if (frame.kind == Update.SNAPSHOT) {
            synced = terminal.restore(frame.bytes);
        } else if (synced && frame.sequence == next) {
            terminal.put(frame.bytes);
        } else {
            synced = false;
        }
        next = frame.sequence + 1;
    }

    boolean synchronizedScreen() {
        return synced;
    }
}
