/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.api.device.rtc;

import li.cil.sedna.api.device.Device;

public interface RealTimeCounter extends Device {

    long getTime();

    int getFrequency();
}
