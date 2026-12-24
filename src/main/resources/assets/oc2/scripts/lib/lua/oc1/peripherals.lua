-- SPDX-License-Identifier: MIT
-- OC1 component names and conventions over the OC2 device bus.
-- Always use the discovered id. Looking up the first device by type breaks
-- component.proxy(address) on a bus with multiple redstone interfaces.
local try = require("oc1.try")
local absolute = {[0]="down", "up", "north", "south", "west", "east"}
local relative = {[0]="down", "up", [3]="front"}

local function integer(value, name)
  if type(value) ~= "number" or not math.tointeger(value) then
    error("invalid " .. name, 3)
  end
  return math.tointeger(value)
end

local function side(value, robot)
  local name = (robot and relative or absolute)[value]
  if not name then error("invalid side", 3) end
  return name
end

-- OC1 inventory and tank indices are one-based, the OC2 wire protocol is not.
local function slot(value, size)
  value = integer(value, "slot")
  if value < 1 or value > (size or 0x7fffffff) then error("invalid slot", 3) end
  return value - 1
end

local function count(value, fluid)
  if value == nil then return fluid and 1000 or 64 end
  return math.max(0, math.min(fluid and 0x7fffffff or 64, integer(value, "count")))
end

local function enchantments(list)
  if type(list) ~= "table" then return nil end
  local copy = {}
  for i=1,math.min(32, #list) do
    local e = list[i]
    if type(e) == "table" and type(e.name) == "string" and type(e.label) == "string"
        and type(e.level) == "number" then
      copy[#copy+1] = {name=e.name, label=e.label, level=e.level, id=type(e.id) == "number" and e.id or nil}
    end
  end
  if #copy > 0 then return copy end
end

local function item(stack)
  if type(stack) ~= "table" or not stack.id or (stack.count or 0) <= 0 then return end
  return {
    name=stack.id, size=stack.count, maxSize=stack.maxStackSize or 64,
    damage=stack.damage or 0, maxDamage=stack.maxDamage or 0,
    label=stack.label or stack.displayName or stack.id, hasTag=not not stack.hasTag,
    lore=type(stack.lore) == "string" and stack.lore or nil, enchantments=enchantments(stack.enchantments)
  }
end

local function fluid(stack, capacity)
  if type(stack) ~= "table" or not stack.id then
    if capacity then return {amount=0, capacity=capacity} end
    return
  end
  return {
    name=stack.name or stack.id, amount=stack.amount, capacity=capacity or stack.capacity,
    label=stack.label or stack.id, hasTag=not not stack.hasTag
  }
end

local function capabilities(devices, id)
  -- Probe only when a method needs dispatch. Never retry a failed write: an
  -- interrupted RPC can already have changed the outputs on the server.
  local methods
  return function(name)
    if not methods then
      local available = {}
      for _, method in ipairs(devices.methods and devices:methods(id) or {}) do
        available[method.name] = true
      end
      methods = available
    end
    return methods[name]
  end
end

local function redstone(call, devices, id)
  local supports = capabilities(devices, id)
  local function unpackLevels(packed)
    local result = {}
    for i=0,5 do result[i] = (packed >> (4*i)) & 15 end
    return result
  end
  local function strength(method, index)
    if index == nil then
      if supports(method .. "s") then return unpackLevels(call(method .. "s")) end
      local result = {}
      for i=0,5 do result[i] = call(method, i) end
      return result
    end
    -- OC1 calls 4 "right" and OC2 calls 4 "left". In both coordinate
    -- systems 4 means west when the front is south, so preserve the number.
    side(index)
    return call(method, index)
  end
  local function setOutput(index, value)
    local method = "getRedstoneOutput"
    if type(index) == "table" then
      local mask, packed = 0, 0
      for i=0,5 do
        if index[i] ~= nil then
          local level = math.max(0, math.min(15, integer(index[i], "signal")))
          mask = mask | (1 << i)
          packed = packed | (level << (4*i))
        end
      end
      if mask ~= 0 and supports("exchangeOutputs") then
        return unpackLevels(call("exchangeOutputs", mask, packed))
      end
      local previous = strength(method)
      for i=0,5 do
        if index[i] ~= nil then call("setRedstoneOutput", i, index[i]) end
      end
      return previous
    end
    side(index)
    value = integer(value, "signal")
    if supports("exchangeOutputs") then
      local shift = 4*index
      local packed = math.max(0, math.min(15, value)) << shift
      return (call("exchangeOutputs", 1 << index, packed) >> shift) & 15
    end
    local previous = strength(method, index)
    call("setRedstoneOutput", index, value)
    return previous
  end
  return {
    getInput=function(index) return strength("getRedstoneInput", index) end,
    getOutput=function(index) return strength("getRedstoneOutput", index) end,
    getComparatorInput=function(index)
      side(index)
      return call("getComparatorInput", index)
    end,
    setOutput=setOutput
  }
end

-- Mirrors OC1 ItemStackArrayValue. Indexed access and iteration are one-based,
-- getAll() exposes the backing map keyed from zero. Empty iteration entries
-- are tables, never nil, otherwise a generic for stops at the first hole.
local pageSize, maxAllSlots = 64, 512
local function stacks(size, read)
  local function fill(page, offset, first, length)
    local ok, raw, reason = try(read, offset, length)
    -- Rich lore or enchantment lists can exceed the RPC reply limit. Only
    -- split this read-only request, and only for the host's exact size error.
    if not ok then
      if raw ~= "message too large" or length <= 1 then error(raw, 0) end
      local half = length // 2
      fill(page, offset, first, half)
      fill(page, offset + half, first + half, length - half)
      return
    end
    if type(raw) ~= "table" then error(reason or "inventory unavailable", 0) end
    for i=1,length do page[first+i] = item(raw[i]) end
  end
  local function snapshot(offset)
    local page = {}
    fill(page, offset, 0, math.min(size - offset, pageSize))
    return page
  end
  -- Capture an ordinary inventory before the caller can transfer items.
  -- Larger modded inventories keep the first page and one moving page.
  local first, current = snapshot(0), 0
  local cachedOffset, cached
  local function get(n)
    n = math.tointeger(n)
    if not n or n < 1 or n > size then return end
    local offset = (n-1) // pageSize * pageSize
    local page = first
    if offset > 0 then
      if offset ~= cachedOffset then cached, cachedOffset = snapshot(offset), offset end
      page = cached
    end
    local entry = page[n-offset]
    if not entry then return end
    -- Scripts may edit returned stacks without changing later reads.
    local copy = {}
    for k,v in pairs(entry) do copy[k] = v end
    if entry.enchantments then copy.enchantments = enchantments(entry.enchantments) end
    return copy
  end
  local array = {n=size}
  function array.count() return size end
  function array.reset() current = 0 end
  function array.getAll()
    if size > maxAllSlots then return nil, "inventory too large for getAll, use the iterator" end
    local all = {}
    for i=1,size do all[i-1] = get(i) or {} end
    return all
  end
  return setmetatable(array, {
    __index=function(_, key)
      if type(key) == "number" then return get(key) end
    end,
    __len=function() return size end,
    __call=function()
      if current < size then
        local entry = get(current + 1)
        current = current + 1
        return entry or {}
      end
    end
  })
end

-- OC2 puts the side before the slot on transposers and after it on robots.
local function inventory(api, call, robot, supports)
  local function location(index, position)
    local direction = side(index, robot)
    local size = call("getItemSlotCount", direction)
    if size == 0 then return nil, "no inventory" end
    return direction, slot(position, size)
  end
  local function inspect(index, position, method)
    local direction, n = location(index, position)
    if not direction then return nil, n end
    local query = method and supports(method) and method or "getItemStackInSlot"
    local value
    if robot then value = call(query, n, direction)
    else value = call(query, direction, n) end
    if query ~= "getItemStackInSlot" then return value end
    local stack = item(value)
    if method == "getSlotStackSize" then return stack and stack.size or 0 end
    if method == "getSlotMaxStackSize" then return stack and stack.maxSize or 0 end
    return stack
  end
  function api.getInventorySize(index)
    local size = call("getItemSlotCount", side(index, robot))
    if size == 0 then return nil, "no inventory" end
    return size
  end
  function api.getInventoryName(index)
    local name = call("getInventoryName", side(index, robot))
    if type(name) ~= "string" or name == "" then return nil, "no inventory" end
    return name
  end
  function api.getStackInSlot(index, position) return inspect(index, position) end
  function api.getSlotStackSize(index, position)
    return inspect(index, position, "getSlotStackSize")
  end
  function api.getSlotMaxStackSize(index, position)
    return inspect(index, position, "getSlotMaxStackSize")
  end
  function api.setStackDisplayName(index, position, label)
    if type(label) ~= "string" then error("expected string", 2) end
    if not supports("setStackDisplayName") then return nil, "renaming unavailable" end
    local direction, n = location(index, position)
    if not direction then return nil, n end
    if robot then return call("setStackDisplayName", n, label, direction) end
    return call("setStackDisplayName", direction, n, label)
  end
  function api.store(index, position, database, target)
    if not supports("store") then return nil, "database unavailable" end
    local direction, n = location(index, position)
    if not direction then return nil, n end
    local dest = slot(target)
    require("oc1.computer")._waitForDatabase(database)
    if robot then return call("store", n, database, dest, direction) end
    return call("store", direction, n, database, dest)
  end
  function api.compareStackToDatabase(index, position, database, target, nbt)
    if not supports("compareStackToDatabase") then return nil, "database unavailable" end
    local direction, n = location(index, position)
    if not direction then return nil, n end
    local dest = slot(target)
    require("oc1.computer")._waitForDatabase(database)
    if robot then return call("compareStackToDatabase", n, database, dest, not not nbt, direction) end
    return call("compareStackToDatabase", direction, n, database, dest, not not nbt)
  end
  function api.getAllStacks(index)
    local direction = side(index, robot)
    local size = call("getItemSlotCount", direction)
    if size == 0 then return nil, "no inventory" end
    return stacks(size, function(first, length)
      if robot then return call("getItemStacks", first, length, direction) end
      return call("getItemStacks", direction, first, length)
    end)
  end
  function api.compareStacks(index, first, second, nbt)
    local direction = side(index, robot)
    if robot then return call("compareStacks", slot(first), slot(second), not not nbt, direction) end
    return call("compareStacks", direction, slot(first), slot(second), not not nbt)
  end
  function api.areStacksEquivalent(index, first, second)
    local direction = side(index, robot)
    if robot then return call("areStacksEquivalent", slot(first), slot(second), direction) end
    return call("areStacksEquivalent", direction, slot(first), slot(second))
  end
  return location
end

local function tanks(api, call, robot)
  local function read(method, direction, n)
    if robot then return call(method, n, direction) end
    return call(method, direction, n)
  end
  local function inspect(direction, n)
    local value = read("getFluidInTank", direction, n)
    local capacity = type(value) == "table" and value.capacity or read("getFluidTankCapacity", direction, n)
    return fluid(value, capacity)
  end
  function api.getTankCount(index)
    local size = call("getFluidTankCount", side(index, robot))
    if size == 0 then return nil, "no tank" end
    return size
  end
  function api.getFluidInTank(index, tank)
    local direction = side(index, robot)
    local size = call("getFluidTankCount", direction)
    if size == 0 then return nil, "no tank" end
    if tank ~= nil then return inspect(direction, slot(tank, size)) end
    local all = {}
    for n=1,size do all[n] = inspect(direction, n-1) end
    return all
  end
  function api.getTankLevel(index, tank)
    local direction = side(index, robot)
    local size = call("getFluidTankCount", direction)
    if size == 0 then return nil, "no tank" end
    local first = tank ~= nil and slot(tank, size)
    local amount = 0
    for n=first or 0, first or size-1 do
      local value = read("getFluidInTank", direction, n)
      if type(value) == "table" then amount = amount + (value.amount or 0) end
    end
    return amount
  end
  function api.getTankCapacity(index, tank)
    local direction = side(index, robot)
    local size = call("getFluidTankCount", direction)
    if size == 0 then return nil, "no tank" end
    if tank ~= nil then return read("getFluidTankCapacity", direction, slot(tank, size)) end
    -- OC1 returns the largest tank capacity, but sums the tank levels.
    local largest = 0
    for n=0,size-1 do largest = math.max(largest, read("getFluidTankCapacity", direction, n)) end
    return largest
  end
end

-- OC1 uses physical slot numbers even on an ISidedInventory. The older OC2
-- endpoints number only the slots accessible on the selected face.
local physicalSlots = {
  getItemSlotCount="getInventorySize", getItemStackInSlot="getStackInSlot",
  getItemStacks="getAllStacks", compareStacks="compareInventoryStacks",
  areStacksEquivalent="areInventoryStacksEquivalent", takeFrom="suckFromSlot", dropInto="dropIntoSlot"
}
local function physicalInventory(call, supports)
  return function(method, ...)
    local name = physicalSlots[method]
    return call(name and supports(name) and name or method, ...)
  end
end

local function containers(api, call, supports, location)
  local function container(method, index, position)
    if not supports(method) then return nil, "fluid containers unavailable" end
    local direction, n = location(index, position)
    if not direction then return nil, n end
    local result = call(method, direction, n)
    if method == "getFluidInContainerInSlot" then
      local value = fluid(result)
      if value then return value end
      -- A valid, empty container has no fluid description either.
      result = call("getContainerCapacityInSlot", direction, n)
      if result >= 0 then return nil end
    end
    if result < 0 then return nil, "item is not a fluid container" end
    return result
  end
  for _, name in ipairs({"getContainerCapacityInSlot", "getContainerLevelInSlot", "getFluidInContainerInSlot"}) do
    api[name] = function(index, position) return container(name, index, position) end
  end
  local function transfer(method, ...)
    if not supports(method) then return nil, "fluid containers unavailable" end
    local moved = call(method, ...)
    return moved > 0, moved
  end
  local function output(index, default) return side(index == nil and default or index) end
  local function optionalSlot(position) return position == nil and -1 or slot(position) end
  function api.transferFluidFromTankToContainer(tank, inventory, position, amount, from, out, outSlot)
    local direction, n = location(inventory, position)
    if not direction then return nil, n end
    return transfer("transferFluidFromTankToContainer", side(tank), direction, n, count(amount, true),
      from == nil and -1 or integer(from, "tank"), output(out, inventory), optionalSlot(outSlot))
  end
  function api.transferFluidFromContainerToTank(inventory, position, tank, amount, out, outSlot)
    local direction, n = location(inventory, position)
    if not direction then return nil, n end
    return transfer("transferFluidFromContainerToTank", direction, n, side(tank), count(amount, true),
      output(out, inventory), optionalSlot(outSlot))
  end
  function api.transferFluidBetweenContainers(source, from, target, to, amount, outA, outB, outSlotA, outSlotB)
    local a, first = location(source, from)
    if not a then return nil, first end
    local b, second = location(target, to)
    if not b then return nil, second end
    return transfer("transferFluidBetweenContainers", a, first, b, second, count(amount, true),
      output(outA, source), output(outB, target), optionalSlot(outSlotA), optionalSlot(outSlotB))
  end
end

local function transposer(call, devices, id)
  local api = {}
  local supports = capabilities(devices, id)
  local inventoryCall = physicalInventory(call, supports)
  local function sizes(a, b)
    return inventoryCall("getItemSlotCount", a), inventoryCall("getItemSlotCount", b)
  end
  local location = inventory(api, inventoryCall, false, supports)
  tanks(api, call, false)
  containers(api, call, supports, location)
  function api.transferItem(source, target, amount, from, to)
    local a, b, limit = side(source), side(target), count(amount)
    -- The three-argument OC2 overload can interact with the world. The
    -- explicit container-only overload preserves OC1's no-inventory behavior.
    local na, nb = sizes(a, b)
    if na == 0 or nb == 0 then return nil, "no inventory" end
    if from == nil and to ~= nil then error("source slot required", 2) end
    local first = from ~= nil and slot(from, na) or -1
    local second = to ~= nil and slot(to, nb) or -1
    if supports("transferItem") then return call("transferItem", a, b, limit, first, second) end
    if second < 0 then return call("moveItems", a, first, b, limit) end
    return call("moveItems", a, first, b, second, limit)
  end
  function api.swap(source, target, from, to, safe)
    if not supports("swap") then return nil, "swap unavailable" end
    local a, b = side(source), side(target)
    local na, nb = sizes(a, b)
    if na == 0 or nb == 0 then return nil, "no inventory" end
    return call("swap", a, b, slot(from, na), slot(to, nb), not not safe)
  end
  function api.getFluidTransferRate()
    if not supports("getFluidTransferRate") then return nil, "fluid transfer rate unavailable" end
    return call("getFluidTransferRate")
  end
  function api.transferFluid(source, target, amount, tank)
    local a, b, limit = side(source), side(target), count(amount, true)
    local rate = api.getFluidTransferRate()
    if rate == 0 then return nil, "device has fluid transfer rate of 0" end
    -- OC1 InventoryTransfer.transferFluid passes this particular source tank
    -- directly to FluidUtils (zero-based), unlike the inspection functions.
    local method = supports("transferFluid") and "transferFluid" or "moveFluid"
    local moved = call(method, a, b, limit, tank ~= nil and integer(tank, "tank") or -1)
    -- OC1's InventoryTransfer subtracts one tick for the synchronized call.
    -- Sleep in the guest so the server thread remains free to service other machines.
    if rate and rate > 0 and moved > 0 then
      local delay = math.floor((moved / rate - .05) * 20)
      if delay > 0 then require("oc1.computer")._waitForCall(math.min(delay, 0x7fffffff)) end
    end
    return moved > 0, moved
  end
  return api
end

local robotTypes = {
  robot=true, block_operations=true, inventory_operations=true,
  tank_operations=true, scanner=true, crafting=true
}
local helpers = {
  side=side, slot=slot, integer=integer, count=count, item=item, fluid=fluid,
  inventory=inventory, tanks=tanks
}

return function(add, devices, list)
  local modules, hardware, moduleSupports = {}, {}, {}
  for _, device in ipairs(list) do
    local id = device.deviceId
    local function call(method, ...) return devices:invoke(id, method, ...) end
    for _, name in ipairs(device.typeNames or {}) do
      if name == "redstone" then
        add(id, "redstone", redstone(call, devices, id))
        break
      elseif name == "transposer" then
        add(id, "transposer", transposer(call, devices, id))
        break
      elseif robotTypes[name] then
        local supports = capabilities(devices, id)
        local invoke = name == "inventory_operations" and physicalInventory(call, supports) or call
        if not modules[name] then modules[name], moduleSupports[name] = invoke, supports end
        hardware[#hardware+1] = {name=name, id=id, call=invoke, supports=supports}
        break
      end
    end
  end
  if modules.robot then
    require("oc1.robot_device")(add, modules, hardware, helpers, moduleSupports)
  end
end
