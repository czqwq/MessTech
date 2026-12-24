-- SPDX-License-Identifier: MIT
-- Wire adapter for the optional native OpenComputers network environment.
-- Only this module handles the private RPC representation of OC values.
local try = require("oc1.try")
local reclaim = require("oc1.memory")
local bridge, connections = {}, {}
local references = setmetatable({}, {__mode = "k"})
local valueMeta = {__metatable = "userdata"}

-- Match OCValues' per-call limits before expanding shared or cyclic tables
-- into JSON. A small Lua graph can otherwise exhaust the guest's memory.
local function packValue(link, value, depth, budget)
  budget = budget or {remaining = 4096}
  budget.remaining = budget.remaining - 1
  assert(depth < 12 and budget.remaining >= 0, "OC value too large or deeply nested")
  if value == nil then return link.bus.null end
  if type(value) == "number" then
    assert(value > -math.huge and value < math.huge, "non-finite OC number")
    return value
  end
  -- Keep long plain text and control-heavy tape data outside the RPC JSON header too.
  if type(value) == "string" and (#value > 1024 or value:find("[%z\1-\31]") or not utf8.len(value)) then
    return link.bus:blob(value)
  end
  if type(value) ~= "table" or value == link.bus.null then return value end
  local reference = references[value]
  if reference then
    assert(reference.link == link and reference.token, "unavailable OpenComputers value")
    return {["$ocValue"] = reference.token}
  end
  assert(not budget[value], "recursive OC table")
  budget[value] = true
  local result, count, highest = {}, 0, 0
  for key, entry in pairs(value) do
    -- A sparse set of numbered channels can look like a CJSON array with gaps.
    -- Use JSON object keys for all non-sequence numeric maps.
    local kind = type(key)
    assert(kind == "number" or kind == "string" or kind == "boolean", "unsupported OC table key")
    assert(key ~= "$ocValue" and key ~= "$blob", "reserved OC2 table key")
    if kind ~= "number" or key <= 0 or key % 1 ~= 0 then highest = -1
    elseif highest >= 0 then highest = math.max(highest, key) end
    count = count + 1
    result[key] = packValue(link, entry, depth + 1, budget)
  end
  budget[value] = nil
  if highest ~= count then
    local object = {}
    for key, entry in pairs(result) do
      local name = tostring(key)
      assert(object[name] == nil, "ambiguous OC table key")
      object[name] = entry
    end
    return object
  end
  return result
end

local function arguments(link, ...)
  local n = select("#", ...)
  if n == 0 then return end -- avoid encoding {} for the zero-argument overload
  assert(n <= 64, "too many OC arguments")
  local values, budget = {}, {remaining = 4096}
  for i = 1, n do values[i] = packValue(link, select(i, ...), 0, budget) end
  return values
end

local function decode(link, data)
  if data == link.bus.null then return nil end
  if type(data) ~= "table" then return data end
  local marker, token = next(data)
  if marker == "$ocValue" and type(token) == "string" and not next(data, marker) then
    local value = link.values[token]
    if not value then
      link.pending[token] = nil
      value = setmetatable({type = "userdata"}, valueMeta)
      link.values[token] = value
      references[value] = {link = link, token = token}
    end
    return value
  end
  local result = {}
  for key, entry in pairs(data) do
    local number = type(key) == "string" and tonumber(key)
    if number and number % 1 == 0 and tostring(number) == key then
      result[number] = decode(link, entry)
    else
      result[key] = decode(link, entry)
    end
  end
  return result
end

local function unpackValues(link, values)
  return table.unpack(decode(link, values), 1, #values)
end

-- OC's checkInteger saturates +infinity before FileSystem.read applies the
-- server's maxReadBuffer. No other argument or RPC may carry a non-finite value.
local function componentArgs(link, filesystem, method, ...)
  if filesystem and method == "read" and select(2, ...) == math.huge then
    return arguments(link, (...), 0x7fffffff, select(3, ...))
  end
  return arguments(link, ...)
end

local function componentResults(link, filesystem, method, values)
  -- The OC bridge uses a negative capacity only for OC's unlimited volumes.
  if filesystem and method == "spaceTotal" and #values == 1 and values[1] == -1 then return math.huge end
  return unpackValues(link, values)
end

local function flush(link)
  assert(not link.detached, "disconnected OpenComputers bridge")
  reclaim()
  -- A finalizer cannot block for an RPC reply. Send released handles on a later
  -- normal invocation; the server also bounds them and closes them at shutdown.
  if next(link.pending) then
    local tokens = {}
    for token in pairs(link.pending) do
      tokens[#tokens + 1] = token
      link.pending[token] = nil
      if #tokens >= 32 then break end
    end
    local ok, reason = pcall(link.bus.invoke, link.bus, link.id, "valueDisposeMany", tokens)
    if not ok then
      for _, token in ipairs(tokens) do
        if not link.values[token] then link.pending[token] = true end
      end
      error(reason, 0)
    end
  end
end

local function rpc(link, name, ...)
  flush(link)
  return link.bus:invoke(link.id, name, ...)
end

local function supports(link, name)
  local bus = link.bus
  if not link.methods or link.generation ~= bus.generation then
    local methods = {}
    for _, method in ipairs(bus.methods and bus:methods(link.id) or {}) do
      methods[method.name] = true
    end
    link.methods, link.generation = methods, bus.generation
  end
  return link.methods[name]
end

local function pause(link, generation, ticks, remaining, retries)
  assert(type(ticks) == "number" and ticks >= 1 and ticks % 1 == 0, "invalid OC invocation reply")
  if ticks > remaining or retries == 0 then error("OC component busy", 0) end
  require("oc1.computer")._waitForCall(ticks)
  if link.detached or generation ~= link.bus.generation then error("OC device bus changed during pause", 0) end
  return remaining - ticks, retries - 1
end

-- Only tryInvoke can say that the OC callback has not started yet. Never
-- infer this from an error message, a returned OC table or a partial batch.
local function callback(link, operation, target, ...)
  if not supports(link, "tryInvoke") then return rpc(link, operation, target, ...) end
  flush(link)
  local method, args = ...
  if operation == "valueInvoke" then
    method, args = "", method
  elseif operation == "valueApply" or operation == "valueUnapply" then
    method, args = "", {...}
  end
  local bus = link.bus
  local generation = bus.generation
  local remaining, retries = 100, 16
  while true do
    local reply
    if args then reply = bus:invoke(link.id, "tryInvoke", operation, target, method, args)
    else reply = bus:invoke(link.id, "tryInvoke", operation, target, method) end
    assert(type(reply) == "table", "invalid OC invocation reply")
    local key, value = next(reply)
    assert(key and next(reply, key) == nil, "invalid OC invocation reply")
    if key == "result" then return value end
    assert(key == "waitTicks", "invalid OC invocation reply")
    -- Release the RPC lock while sleeping. Reuse the already packed arguments,
    -- including blob handles, without re-running a user-provided table iterator.
    remaining, retries = pause(link, generation, value, remaining, retries)
  end
end

local function referenceOf(value)
  local ref = references[value]
  assert(ref and ref.token, "disposed OpenComputers value")
  return ref
end

local function description(ref)
  if not ref.methods then
    ref.methods, ref.fields = rpc(ref.link, "valueMethods", ref.token), rpc(ref.link, "valueFields", ref.token)
  end
  return ref.methods, ref.fields
end

local valueMethod = {
  __call = function(method, ...)
    local ref = referenceOf(method.proxy)
    return unpackValues(ref.link, callback(ref.link, "valueCall", ref.token, method.name, arguments(ref.link, ...)))
  end,
  __tostring = function(method)
    local ref = referenceOf(method.proxy)
    return decode(ref.link, rpc(ref.link, "valueDoc", ref.token, method.name)) or "function"
  end
}

function valueMeta.__index(value, key)
  local ref = referenceOf(value)
  local link, token = ref.link, ref.token
  if type(key) == "string" then
    local methods, fields = description(ref)
    if fields[key] then
      if fields[key].getter then
        return unpackValues(link, callback(link, "valueCall", token, key))
      end
      return nil
    end
    if methods[key] ~= nil then
      return setmetatable({proxy = value, name = key}, valueMethod)
    end
  end
  return decode(link, callback(link, "valueApply", token, packValue(link, key, 0)))
end

function valueMeta.__pairs(value)
  local methods, fields = description(referenceOf(value))
  local members = {type = "userdata"}
  for name in pairs(methods) do
    if not fields[name] then members[name] = value[name] end
  end
  return next, members
end

function valueMeta.__newindex(value, key, item)
  local ref = referenceOf(value)
  local link, token = ref.link, ref.token
  if type(key) == "string" then
    local _, fields = description(ref)
    if fields[key] then
      assert(fields[key].setter, "field is read-only")
      callback(link, "valueCall", token, key, arguments(link, item))
      return
    end
  end
  callback(link, "valueUnapply", token, packValue(link, key, 0), packValue(link, item, 0))
end

function valueMeta.__call(value, ...)
  local ref = referenceOf(value)
  return unpackValues(ref.link, callback(ref.link, "valueInvoke", ref.token, arguments(ref.link, ...)))
end

function valueMeta.__gc(value)
  local ref = references[value]
  if ref and ref.token then ref.link.pending[ref.token] = true end
end

function bridge.dispose(value)
  local ref = references[value]
  if not ref or not ref.token then return false end
  local link, token = ref.link, ref.token
  local disposed = rpc(link, "valueDispose", token)
  ref.token, link.values[token] = nil, nil
  return disposed
end

local function connect(bus, id)
  local link = {bus = bus, id = id, visible = {}, values = setmetatable({}, {__mode = "v"}), pending = {}}
  function link.describe(address)
    return rpc(link, "methods", address), rpc(link, "fields", address)
  end
  function link.doc(address, name)
    return decode(link, rpc(link, "doc", address, name))
  end
  function link.slot(address)
    return rpc(link, "slot", address)
  end
  function link.invoke(address, name, ...)
    local filesystem = link.visible[address] == "filesystem"
    local values = callback(link, "call", address, name, componentArgs(link, filesystem, name, ...))
    return componentResults(link, filesystem, name, values)
  end
  function link.batch(address, calls)
    local filesystem = link.visible[address] == "filesystem"
    local requests = {}
    for i, call in ipairs(calls) do
      local method, args = assert(call.method), call.args or {}
      requests[i] = {method = method, args = componentArgs(link, filesystem, method,
        table.unpack(args, 1, args.n or #args))}
    end
    if #requests == 0 then return {} end
    local results = rpc(link, "batch", address, requests)
    local decoded = {}
    for i, row in ipairs(results) do
      decoded[i] = table.pack(componentResults(link, filesystem, requests[i].method, row))
    end
    return decoded
  end
  return link
end

local function connection(devices, id)
  local link = connections[id]
  if not link or link.bus ~= devices then
    link = connect(devices, id)
    connections[id] = link
  end
  return link
end

-- A local transposer or robot reaches the same OC database as a native
-- callback. Only poll the read-only pause status; never repeat the operation.
function bridge.waitForDatabase(devices, id, address)
  local link = connection(devices, id)
  if type(address) ~= "string" or not supports(link, "databaseWaitTicks") then return end
  local generation, remaining, retries = devices.generation, 100, 16
  while true do
    local ticks = rpc(link, "databaseWaitTicks", address)
    if generation ~= devices.generation then error("OC device bus changed during pause", 0) end
    if ticks == 0 then return end
    remaining, retries = pause(link, generation, ticks, remaining, retries)
  end
end

function bridge.deviceInfo(devices, id)
  local link = connection(devices, id)
  if supports(link, "getDeviceInfo") then return rpc(link, "getDeviceInfo") end
end

local function detachDisk(address)
  local fs = package.loaded["oc1.filesystem"]
  if fs then fs._disconnected(address) end
end

-- A bridge that has left the OC2 bus can no longer emit removal signals.
-- Its cached OC addresses survive failed list calls, unlike a single scan.
function bridge.reconcile(devices, bridges)
  for id, link in pairs(connections) do
    if link.bus == devices and not bridges[id] then
      link.detached, connections[id] = true, nil
      for address, kind in pairs(link.visible) do
        if kind == "filesystem" then detachDisk(address) end
      end
    end
  end
end

function bridge.pullSignal(devices, id)
  local link = connection(devices, id)
  local signal = rpc(link, "pullSignal")
  if signal[1] == "component_added" or signal[1] == "component_removed" then
    if type(signal[2]) ~= "string" or type(signal[3]) ~= "string" then return end
  end
  local component = package.loaded.component
  if component and component._nativeChanged then
    if signal[1] == "component_added" and component._nativeChanged(signal[2], signal[3]) == false then return end
    if signal[1] == "component_removed" and component._nativeChanged(signal[2], nil, signal[3]) == false then return end
  end
  if signal[1] == "component_removed" then
    if link.visible[signal[2]] == signal[3] then link.visible[signal[2]] = nil end
    if signal[3] == "filesystem" then detachDisk(signal[2]) end
  elseif signal[1] == "component_added" then
    link.visible[signal[2]] = signal[3]
  end
  return unpackValues(link, signal)
end

function bridge.discover(add, devices, id)
  local link = connection(devices, id)
  -- A robot can host private OC components without exposing a network card.
  local connected, address = try(rpc, link, "getAddress")
  if connected then link.modem = type(address) == "string" and address ~= "" and address or nil end
  if link.modem then
    local modem = {}
    for _, name in ipairs({"close", "isOpen", "isWireless", "isWired", "maxPacketSize", "maxOpenPorts"}) do
      modem[name] = function(...) return rpc(link, name, ...) end
    end
    function modem.open(...)
      if supports(link, "openPort") then return unpackValues(link, rpc(link, "openPort", ...)) end
      local ok, value = try(rpc, link, "open", ...)
      if ok then return value end
      if value == "Too many open OC ports" then return nil, "too many open ports" end
      error(value, 0)
    end
    function modem.send(address, port, ...)
      return rpc(link, "send", address, port, arguments(link, ...))
    end
    function modem.broadcast(port, ...)
      return rpc(link, "broadcast", port, arguments(link, ...))
    end
    function modem.getWakeMessage()
      return unpackValues(link, rpc(link, "getWakeMessage"))
    end
    function modem.setWakeMessage(message, fuzzy)
      local packed = packValue(link, message, 0)
      if fuzzy == nil then return unpackValues(link, rpc(link, "setWakeMessage", packed)) end
      return unpackValues(link, rpc(link, "setWakeMessage", packed, fuzzy))
    end
    add(link.modem, "modem", modem)
  end
  -- A disconnected bridge must not hide the machine's other components.
  local listed, visible = try(rpc, link, "list")
  -- Only a successful enumeration confirms removal. Keep the last known
  -- addresses across a transient RPC failure so the next scan can reconcile.
  if listed and type(visible) == "table" then
    for address, kind in pairs(link.visible) do
      if kind == "filesystem" and visible[address] ~= kind then detachDisk(address) end
    end
    link.visible = visible
  else
    visible = link.visible
  end
  local keys = {}
  for address in pairs(visible) do keys[#keys + 1] = address end
  table.sort(keys)
  for _, address in ipairs(keys) do
    local entry = add(address, visible[address])
    if entry then entry.remote = link end
  end
end

return bridge
