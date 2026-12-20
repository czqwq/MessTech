/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

/** A protocol-level refusal with a message suitable for an untrusted guest. */
final class RpcException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    RpcException(String message) {
        super(message, null, false, false);
    }
}
