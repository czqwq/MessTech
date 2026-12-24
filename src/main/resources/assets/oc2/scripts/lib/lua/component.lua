-- SPDX-License-Identifier: MIT
-- OpenOS component discovery on the OC2 device bus. Each result of list() is
-- both an address -> type table and an independent callable iterator.
local check = require("oc1.check")
local reclaim = require("oc1.memory")
local try = require("oc1.try")
local component = {}
local entries, order, primary, previous = nil, nil, {}, nil
local announcedAdded, announcedRemoved = {}, {}
local removedPrimary = {}
local proxies = setmetatable({}, {__mode = "v"})
local providers = {"oc1.platform", "oc1.gpu", "oc1.drives", "oc1.peripherals"}
local hostId, lastScan, generation
local vanillaNames = {
  beacon="beacon", brewing_stand="brewing_stand", comparator="comparator",
  furnace="furnace", note_block="note_block", spawner="mob_spawner",
  jukebox="jukebox", sign="sign"
}
local energyMethods = {
  isEnergyProvider="canExtractEnergy", isEnergyReceiver="canReceiveEnergy",
  getEnergyStored="getEnergyStored", getMaxEnergyStored="getMaxEnergyStored"
}

local function hasType(dev, name)
  for _, tag in ipairs(dev.typeNames or {}) do
    if tag == name then return true end
  end
  return false
end

local function deviceType(dev)
  -- Multiple HLAPI devices on one face share an id. A furnace should still
  -- appear as a furnace when its inventory was registered first.
  for _, name in ipairs(dev.typeNames) do
    if vanillaNames[name] then return vanillaNames[name] end
  end
  if hasType(dev, "energy_storage") then return "energy_handler" end
  return dev.typeNames[1]
end

local function detectHost(devices, list)
  if hostId then return hostId end
  for _, dev in ipairs(list) do
    if hasType(dev, "system") then
      local ok, value = try(devices.invoke, devices, dev.deviceId, "address")
      hostId = (ok and type(value) == "string" and value) or dev.deviceId
      return hostId
    end
  end
  return "00000000-0000-0000-0000-000000000001"
end

local function now()
  return computer and computer.uptime and computer.uptime() or os.clock()
end

local function scan(refresh)
  reclaim()
  local devices = require("devices")
  local list = devices:list()
  local machine = detectHost(devices, list)
  local found, addresses = {}, {}
  local function add(address, kind, callbacks, slot, docs)
    if found[address] or not address or not kind then return end
    found[address] = {address = address, type = kind, slot = slot or -1,
      callbacks = callbacks, docs = docs}
    addresses[#addresses + 1] = address
    return found[address]
  end

  -- Prefer the terminal and disks of this VM over those on an attached OC1 bus.
  for _, name in ipairs(providers) do
    require(name)(add, devices, list, machine)
  end
  local bridges = {}
  for _, dev in ipairs(list) do
    if hasType(dev, "opencomputers") then
      bridges[dev.deviceId] = true
      require("oc1.bridge").discover(add, devices, dev.deviceId)
    end
  end
  local bridge = package.loaded["oc1.bridge"]
  if bridge then bridge.reconcile(devices, bridges) end
  for _, dev in ipairs(list) do
    if dev.typeNames and not hasType(dev, "system") then
      local entry = add(dev.deviceId, deviceType(dev))
      if entry then
        entry.bus = devices
        entry.energy = hasType(dev, "energy_storage")
      end
    end
  end

  for addr, old in pairs(entries or {}) do
    local entry = found[addr]
    if not entry or entry.type ~= old.type then
      proxies[addr] = nil
      if primary[old.type] == addr then
        removedPrimary[old.type], primary[old.type] = addr, nil
      end
    elseif refresh or generation ~= devices.generation or entry.bus ~= old.bus or entry.remote ~= old.remote then
      proxies[addr] = nil
    elseif entry.remote or entry.bus then
      entry.methods, entry.fields, entry.docs = old.methods, old.fields, old.docs
    end
  end
  entries, order, lastScan, generation = found, addresses, now(), devices.generation
  if not previous then
    previous = {}
    for addr, entry in pairs(found) do previous[addr] = entry.type end
  end
end

function component.refresh()
  scan(true)
end

-- Native OC and the OC2 bus may report one transition in either order. If a
-- rescan got there first, consume its matching native notification only once.
function component._nativeChanged(address, kind, removed)
  if type(address) ~= "string" or type(kind or removed) ~= "string" then return false end
  local announced = kind and announcedAdded or announcedRemoved
  local duplicate = announced[address] == (kind or removed)
  announced[address] = nil
  if duplicate then return false end
  -- An opposite transition makes a delayed marker for this UUID obsolete.
  announcedAdded[address], announcedRemoved[address] = nil, nil
  if previous then previous[address] = kind end
  if entries and entries[address] then
    -- Removal and immediate replacement can share a UUID and a type but
    -- carry a different set of callbacks, as with OC adapter upgrades.
    proxies[address] = nil
    entries[address].methods = nil
  end
  lastScan = nil
  return true
end

-- A single hot-plug notification may be delivered to several threads. Only
-- the first one should select a replacement primary and broadcast its change.
function component._hotplug(signal, address, kind)
  if type(kind) ~= "string" or type(address) ~= "string" then return end
  if signal == "component_removed" then
    if primary[kind] ~= address and removedPrimary[kind] ~= address then return end
    if primary[kind] == address then primary[kind] = nil end
    removedPrimary[kind] = nil
    require("oc1.computer").pushSignal("component_unavailable", kind)
  elseif signal ~= "component_added" or primary[kind] then
    return
  end
  if component.isAvailable(kind) then
    require("oc1.computer").pushSignal("component_available", kind)
  end
end

-- Keep this baseline distinct from the user-visible cache. Listing components
-- must not eat an insertion/removal signal which event.pull has yet to deliver.
function component._changes()
  scan()
  local added, removed, snapshot = {}, {}, {}
  for addr, entry in pairs(entries) do
    snapshot[addr] = entry.type
    if previous[addr] ~= entry.type then added[addr] = entry.type end
  end
  for addr, kind in pairs(previous) do
    if snapshot[addr] ~= kind then removed[addr] = kind end
  end
  previous = snapshot
  -- Other listeners can see the same bus change before the native event.
  -- Their empty rescans must not discard the outstanding notifications.
  if next(added) or next(removed) then announcedAdded, announcedRemoved = added, removed end
  return added, removed
end

local function lookup(address)
  check(1, address, "string")
  if not lastScan or not entries[address] then scan() end
  if not entries[address] then return nil, "no such component" end
  return entries[address]
end

-- An address can disappear between list(), slot() and the two metadata RPCs.
-- OC reports discovery failures as nil, reason. Invoking a method still raises.
local function unavailable(entry, reason)
  if entries[entry.address] == entry then
    proxies[entry.address], entry.methods, lastScan = nil, nil, nil
  end
  if type(reason) == "string" and reason:find("No such OC component", 1, true) then
    reason = "no such component"
  end
  return nil, reason or "no such component"
end

local function describe(entry)
  if entry.methods then return entry end
  local methods, fields = {}, {}
  if entry.remote then
    local ok
    ok, methods, fields = try(entry.remote.describe, entry.address)
    if not ok then return unavailable(entry, methods) end
    for name in pairs(fields) do methods[name] = nil end
  elseif entry.bus then
    local ok, descriptors = try(entry.bus.methods, entry.bus, entry.address)
    if not ok then return unavailable(entry, descriptors) end
    entry.docs = {}
    for _, method in ipairs(descriptors) do
      methods[method.name] = false
      entry.docs[method.name] = method.description
    end
    if entry.energy then
      for name in pairs(energyMethods) do methods[name] = false end
    end
  else
    for name, callback in pairs(entry.callbacks) do
      if type(callback) == "function" then methods[name] = false end
    end
  end
  entry.methods, entry.fields = methods, fields
  return entry
end

function component.list(filter, exact)
  check(1, filter, "string", "nil")
  scan()
  local result, keys = {}, {}
  for _, address in ipairs(order) do
    local name = entries[address].type
    if not filter or name == filter or (not exact and name:find(filter, 1, true)) then
      result[address] = name
      keys[#keys + 1] = address
    end
  end
  local index = 0
  return setmetatable(result, {__call = function()
    index = index + 1
    local address = keys[index]
    if address then return address, result[address] end
  end})
end

function component.get(prefix, kind)
  check(1, prefix, "string")
  for address in component.list(kind, true) do
    if address:sub(1, #prefix) == prefix then return address end
  end
  return nil, "no such component"
end

function component.type(address)
  local entry, reason = lookup(address)
  if entry then return entry.type end
  return nil, reason
end

function component.slot(address)
  local entry, reason = lookup(address)
  if entry and entry.remote then
    local ok, slot = try(entry.remote.slot, address)
    if not ok then return unavailable(entry, slot) end
    return slot
  end
  if entry then return entry.slot end
  return nil, reason
end

local function copy(t)
  local result = {}
  for key, value in pairs(t) do result[key] = value end
  return result
end

function component.methods(address)
  local entry, reason = lookup(address)
  if entry then entry, reason = describe(entry) end
  if not entry then return nil, reason end
  return copy(entry.methods)
end

local function copyFields(entry)
  local fields = {}
  for key, field in pairs(entry.fields) do fields[key] = copy(field) end
  return fields
end

function component.fields(address)
  local entry, reason = lookup(address)
  if entry then entry, reason = describe(entry) end
  if not entry then return nil, reason end
  return copyFields(entry)
end

function component.doc(address, name)
  check(2, name, "string")
  local entry = assert(lookup(address))
  if entry.remote then return entry.remote.doc(address, name) end
  assert(describe(entry))
  return entry.docs and entry.docs[name]
end

function component.invoke(address, name, ...)
  check(2, name, "string")
  local entry = assert(lookup(address))
  if entry.remote then return entry.remote.invoke(address, name, ...) end
  if entry.bus then
    if entry.energy and energyMethods[name] then
      -- OC2 exposes the side already selected by the bus interface.
      return entry.bus:invoke(address, energyMethods[name])
    end
    if entry.type == "beacon" and (name == "getPrimaryEffect" or name == "getSecondaryEffect") then
      name = name .. "Name"
    end
    local value = entry.bus:invoke(address, name, ...)
    if value ~= entry.bus.null then return value end
  else
    local callback = entry.callbacks[name]
    if type(callback) ~= "function" then error("no such method", 2) end
    return callback(...)
  end
end

function component.dispose(value)
  return require("oc1.bridge").dispose(value)
end

-- This extension batches native calls into one round trip. A failed operation
-- stops the batch. It cannot undo changes made by preceding operations.
function component.batch(address, calls)
  check(2, calls, "table")
  local entry = assert(lookup(address))
  if entry.remote then return entry.remote.batch(address, calls) end
  local results = {}
  for i, call in ipairs(calls) do
    local args = call.args or {}
    results[i] = table.pack(component.invoke(address, call.method,
      table.unpack(args, 1, args.n or #args)))
  end
  return results
end

local callbackMeta = {
  __call = function(method, ...)
    return component.invoke(method.address, method.name, ...)
  end,
  __tostring = function(method)
    return component.doc(method.address, method.name) or "function"
  end
}

local proxyMeta = {
  __index = function(proxy, key)
    local field = proxy.fields[key]
    if field and field.getter then return component.invoke(proxy.address, key) end
  end,
  __newindex = function(proxy, key, value)
    local field = proxy.fields[key]
    if field and field.setter then return component.invoke(proxy.address, key, value) end
    if field and field.getter then error("field is read-only", 2) end
    rawset(proxy, key, value)
  end,
  __pairs = function(proxy)
    local key, value, inFields
    return function()
      if not inFields then
        repeat key, value = next(proxy, key) until key ~= "fields"
        if key then return key, value end
        inFields = true
      end
      key, value = next(proxy.fields, key)
      return key, value
    end
  end
}

function component.proxy(address)
  local entry, reason = lookup(address)
  if not entry then return nil, reason end
  if proxies[address] then return proxies[address] end
  local slot, failure = component.slot(address)
  if slot == nil then return nil, failure end
  entry, reason = describe(entry)
  if not entry then return nil, reason end
  local proxy = {address = address, type = entry.type, slot = slot, fields = copyFields(entry)}
  for name in pairs(entry.methods) do
    if proxy[name] == nil then
      proxy[name] = setmetatable({address = address, name = name}, callbackMeta)
    end
  end
  proxies[address] = setmetatable(proxy, proxyMeta)
  return proxy
end

function component.isAvailable(kind)
  check(1, kind, "string")
  if not lastScan or now() - lastScan >= 1 then scan() end
  if primary[kind] then return true end
  for _, addr in ipairs(order) do
    if entries[addr].type == kind then
      primary[kind] = addr
      return true
    end
  end
  return false
end

function component.isPrimary(address)
  local kind = component.type(address)
  return kind ~= nil and component.isAvailable(kind) and primary[kind] == address
end

function component.getPrimary(kind)
  assert(component.isAvailable(kind), "no primary '" .. kind .. "' available")
  return assert(component.proxy(primary[kind]))
end

function component.setPrimary(kind, address)
  check(1, kind, "string")
  if address ~= nil then address = assert(component.get(address, kind)) end
  local old = primary[kind]
  if old == address then return end
  primary[kind] = address
  local machine = require("oc1.computer")
  if old then machine.pushSignal("component_unavailable", kind) end
  if address then machine.pushSignal("component_available", kind) end
end

return setmetatable(component, {
  __index = function(_, key) return component.getPrimary(key) end,
  __pairs = function(t)
    local values = {}
    for key, value in next, t do values[key] = value end
    for kind, address in pairs(primary) do
      if not values[kind] then values[kind] = component.proxy(address) end
    end
    return next, values
  end
})
