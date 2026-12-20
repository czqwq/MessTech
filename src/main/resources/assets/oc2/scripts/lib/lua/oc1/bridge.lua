-- SPDX-License-Identifier: MIT
-- Wire adapter for the optional native OpenComputers network environment.
-- Only this module handles the private RPC representation of OC values.
local bridge, connections = {}, {}
local references = setmetatable({}, {__mode = "k"})
local valueMeta = {__metatable = "userdata"}

local function packValue(link, value, depth)
  if value == nil then return link.bus.null end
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
  assert(depth <= 24, "component argument is recursive or too deeply nested")
  local result = {}
  for key, entry in pairs(value) do
    -- A sparse set of numbered channels can look like a CJSON array with gaps.
    -- Use JSON object keys for all non-sequence numeric maps.
    result[key] = packValue(link, entry, depth + 1)
  end
  local count, highest = 0, 0
  for key in pairs(result) do
    if type(key) ~= "number" or key <= 0 or key % 1 ~= 0 then highest = -1 break end
    highest, count = math.max(highest, key), count + 1
  end
  if highest ~= count then
    local object = {}
    for key, entry in pairs(result) do object[tostring(key)] = entry end
    return object
  end
  return result
end

local function arguments(link, ...)
  local n = select("#", ...)
  if n == 0 then return end -- avoid encoding {} for the zero-argument overload
  local values = {}
  for i = 1, n do values[i] = packValue(link, select(i, ...), 0) end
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

local function flush(link)
  -- A finalizer cannot block for an RPC reply. Send released handles on a later
  -- normal invocation; the server also bounds them and closes them at shutdown.
  if next(link.pending) then
    local tokens = {}
    for token in pairs(link.pending) do
      tokens[#tokens + 1] = token
      link.pending[token] = nil
      if #tokens >= 32 then break end
    end
    link.bus:invoke(link.id, "valueDisposeMany", tokens)
  end
end

local function rpc(link, name, ...)
  flush(link)
  return link.bus:invoke(link.id, name, ...)
end

local function referenceOf(value)
  local ref = references[value]
  assert(ref and ref.token, "disposed OpenComputers value")
  return ref
end

local function description(ref)
  if not ref.methods then
    ref.methods = rpc(ref.link, "valueMethods", ref.token)
    ref.fields = rpc(ref.link, "valueFields", ref.token)
  end
  return ref.methods, ref.fields
end

local valueMethod = {
  __call = function(method, ...)
    local ref = referenceOf(method.proxy)
    return unpackValues(ref.link, rpc(ref.link, "valueCall", ref.token, method.name, arguments(ref.link, ...)))
  end,
  __tostring = function(method)
    local ref = referenceOf(method.proxy)
    return rpc(ref.link, "valueDoc", ref.token, method.name) or "function"
  end
}

function valueMeta.__index(value, key)
  local ref = referenceOf(value)
  local link, token = ref.link, ref.token
  if type(key) == "string" then
    local methods, fields = description(ref)
    if fields[key] then
      if fields[key].getter then
        return unpackValues(link, rpc(link, "valueCall", token, key))
      end
      return nil
    end
    if methods[key] ~= nil then
      return setmetatable({proxy = value, name = key}, valueMethod)
    end
  end
  return decode(link, rpc(link, "valueApply", token, packValue(link, key, 0)))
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
      rpc(link, "valueCall", token, key, arguments(link, item))
      return
    end
  end
  rpc(link, "valueUnapply", token, packValue(link, key, 0), packValue(link, item, 0))
end

function valueMeta.__call(value, ...)
  local ref = referenceOf(value)
  return unpackValues(ref.link, rpc(ref.link, "valueInvoke", ref.token, arguments(ref.link, ...)))
end

function valueMeta.__gc(value)
  local ref = references[value]
  if ref and ref.token then ref.link.pending[ref.token] = true end
end

function bridge.dispose(value)
  local ref = references[value]
  if not ref or not ref.token then return false end
  local link, token = ref.link, ref.token
  ref.token, link.values[token] = nil, nil
  return rpc(link, "valueDispose", token)
end

local function connect(bus, id)
  local link = {bus = bus, id = id, values = setmetatable({}, {__mode = "v"}), pending = {}}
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
    return unpackValues(link, rpc(link, "call", address, name, arguments(link, ...)))
  end
  function link.batch(address, calls)
    local requests = {}
    for i, call in ipairs(calls) do
      local args = call.args or {}
      requests[i] = {method = assert(call.method), args = arguments(link,
        table.unpack(args, 1, args.n or #args))}
    end
    if #requests == 0 then return {} end
    local results = rpc(link, "batch", address, requests)
    local decoded = {}
    for i, row in ipairs(results) do
      decoded[i] = table.pack(unpackValues(link, row))
    end
    return decoded
  end
  return link
end

local function connection(devices, id)
  local link = connections[id]
  if not link then
    link = connect(devices, id)
    connections[id] = link
  end
  return link
end

function bridge.pullSignal(devices, id)
  local link = connection(devices, id)
  local signal = rpc(link, "pullSignal")
  local component = package.loaded.component
  if component and component._nativeChanged then
    if signal[1] == "component_added" then component._nativeChanged(signal[2], signal[3]) end
    if signal[1] == "component_removed" then component._nativeChanged(signal[2], nil) end
  end
  return unpackValues(link, signal)
end

function bridge.discover(add, devices, id)
  local link = connection(devices, id)
  local modem = {}
  for _, name in ipairs({"open", "close", "isOpen", "isWireless", "isWired", "maxPacketSize", "maxOpenPorts"}) do
    modem[name] = function(...) return rpc(link, name, ...) end
  end
  function modem.send(address, port, ...)
    return rpc(link, "send", address, port, arguments(link, ...))
  end
  function modem.broadcast(port, ...)
    return rpc(link, "broadcast", port, arguments(link, ...))
  end
  local connected, address = pcall(rpc, link, "getAddress")
  if not connected then return end -- a disconnected bridge must not hide local components
  add(address, "modem", modem)
  local visible = rpc(link, "list")
  local keys = {}
  for address in pairs(visible) do keys[#keys + 1] = address end
  table.sort(keys)
  for _, address in ipairs(keys) do
    local entry = add(address, visible[address])
    if entry then entry.remote = link end
  end
end

return bridge
