/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.rpc;

import java.lang.reflect.Type;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import li.cil.oc2.api.bus.device.object.Callback;

/**
 * A Gson type adapter for a type used as a parameter or return value of an {@link RPCMethod}.
 * <p>
 * Method parameters and return values cross the virtual machine boundary as JSON, serialized with
 * {@link Gson}. Register exact types via {@link li.cil.oc2.api.API#registerRPCTypeAdapter}.
 *
 * @param type        the type the adapter applies to.
 * @param typeAdapter the adapter, as accepted by {@link GsonBuilder#registerTypeAdapter(Type, Object)}.
 * @see RPCMethod
 * @see Callback
 */
public record RPCTypeAdapter(Class<?> type, Object typeAdapter) {}
