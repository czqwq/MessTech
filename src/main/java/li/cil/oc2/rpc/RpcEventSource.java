/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

/** Optional hooks on a callback object. A peripheral can be mounted on more than one machine. */
public interface RpcEventSource {

    void mountRpc(RpcContext context);

    void unmountRpc(RpcContext context);
}
