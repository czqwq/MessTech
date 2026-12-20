/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.l4;

import java.nio.ByteBuffer;

import javax.annotation.Nullable;

public interface SessionLayer {

    interface Receiver {

        @Nullable
        ByteBuffer receive(AbstractSession session);

        void cancel();
    }

    default void onTick() {}

    default void onStop() {}

    void receiveSession(Receiver receiver);

    void sendSession(AbstractSession session, @Nullable ByteBuffer data);
}
