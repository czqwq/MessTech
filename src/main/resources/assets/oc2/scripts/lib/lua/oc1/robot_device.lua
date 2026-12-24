-- SPDX-License-Identifier: MIT
-- OC1 robot actions block until completion. The native OC2 module remains
-- available for programs that want the asynchronous queue and position API.
local movement = {[0]="downward", "upward", "backward", "forward"}
local try = require("oc1.try")
-- OC2 RpcSide names a side from the front observer's perspective. OC1's
-- right (4) and RpcSide.LEFT both rotate the robot's facing around UP.
local faces = {[0]="down", "up", "back", "front", "left", "right"}
local actionNames = {swing="excavate", place="place", use="use"}

local function wait()
  if os.sleep then os.sleep(0.05)
  else require("posix.time").nanosleep({tv_sec=0, tv_nsec=50000000}) end
end

local function action(call, operation, direction)
  local clock = require("oc2.clock")
  local deadline = clock.deadline(30000)
  -- Capture the id in the enqueue call. Another process can enqueue a
  -- command before a separate getLastActionId call reaches the robot.
  local id = call(operation, direction)
  while id < 0 do
    if clock.expired(deadline) then return nil, "already moving" end
    wait()
    id = call(operation, direction)
  end
  -- Do not consume the shared device event stream while waiting.
  while true do
    local result = call("getActionResult", id)
    if result == "SUCCESS" then return true end
    if result == "FAILURE" then return nil, "impossible move" end
    if result ~= "INCOMPLETE" then return nil, "unknown action" end
    if clock.expired(deadline) then return nil, "action timed out" end
    wait()
  end
end

local function inventoryController(api, call, robot, h, supports)
  -- peripherals.physicalInventory translates the legacy names used below
  -- to physical slot calls whenever the installed module supports them.
  h.inventory(api, call, true, supports)
  function api.getStackInInternalSlot(n) return robot.stack(n) end
  function api.isEquivalentTo(n) return robot.call("isEquivalentTo", robot.index(n)) end
  function api.equip()
    if not supports("equip") then return nil, "no tool slot" end
    return call("equip")
  end
  function api.storeInternal(position, database, target)
    if not supports("storeInternal") then return nil, "database unavailable" end
    local n, dest = h.slot(position, robot.api.inventorySize()), h.slot(target)
    require("oc1.computer")._waitForDatabase(database)
    return call("storeInternal", n, database, dest)
  end
  function api.compareToDatabase(position, database, target, nbt)
    if not supports("compareToDatabase") then return nil, "database unavailable" end
    local n, dest = h.slot(position, robot.api.inventorySize()), h.slot(target)
    require("oc1.computer")._waitForDatabase(database)
    return call("compareToDatabase", n, database, dest, not not nbt)
  end
  local function itemInventory(position)
    local index = h.slot(position, robot.api.inventorySize())
    local size = supports("getItemInventorySize") and call("getItemInventorySize", index) or 0
    return index, size
  end
  function api.getItemInventorySize(position)
    local _, size = itemInventory(position)
    if size == 0 then return 0, "no item inventory" end
    return size
  end
  for _, name in ipairs({"dropIntoItemInventory", "suckFromItemInventory"}) do
    api[name] = function(position, slot, amount)
      local index, size = itemInventory(position)
      if size == 0 or not supports(name) then return 0, "no item inventory" end
      return call(name, index, h.slot(slot, size), h.count(amount))
    end
  end
  function api.dropIntoSlot(index, position, amount, fromSide)
    if fromSide ~= nil and fromSide ~= (index ~ 1) then return nil, "unsupported access side" end
    local direction = h.side(index, true)
    local size = call("getItemSlotCount", direction)
    if size == 0 then return nil, "no inventory" end
    local moved = call("dropInto", h.slot(position, size), h.count(amount), direction)
    if moved > 0 then return true end
    return false, "inventory full/invalid slot"
  end
  function api.suckFromSlot(index, position, amount, fromSide)
    if fromSide ~= nil and fromSide ~= (index ~ 1) then return nil, "unsupported access side" end
    local direction = h.side(index, true)
    local size = call("getItemSlotCount", direction)
    if size == 0 then return nil, "no inventory" end
    local moved = call("takeFrom", h.slot(position, size), h.count(amount), direction)
    return moved > 0 and moved or false
  end
end

local function tankController(api, call, robot, h)
  h.tanks(api, call, true)
  function api.getFluidInInternalTank(n)
    if n ~= nil then h.slot(n, 1) end
    return h.fluid(robot.call("getFluid"))
  end
  function api.getTankLevelInSlot(n) return call("getTankLevelInSlot", robot.index(n)) end
  function api.getTankCapacityInSlot(n) return call("getTankCapacityInSlot", robot.index(n)) end
  function api.getFluidInTankInSlot(n) return h.fluid(call("getFluidInTankInSlot", robot.index(n))) end
  function api.drain(amount)
    local moved = call("moveFrom", h.count(amount, true))
    if moved > 0 then return true, moved end
    return nil, "incompatible or no fluid"
  end
  function api.fill(amount)
    local moved = call("moveInto", h.count(amount, true))
    if moved > 0 then return true, moved end
    return nil, "no space"
  end
end

local function geolyzer(api, call, robot, h, supports)
  local function query(method, ...)
    local ok, value = try(call, method, ...)
    if ok then return value end
    if type(value) ~= "string" then error(value, 0) end
    return nil, value
  end
  function api.canSeeSky() return call("canSeeSky") end
  function api.isSunVisible() return call("isSunVisible") end
  function api.analyze(index, options)
    local face = assert(faces[index], "invalid side")
    if options == nil then return query("analyze", face) end
    if type(options) ~= "table" then error("expected table", 2) end
    return query("analyze", face, options)
  end
  function api.store(index, database, target)
    local face = assert(faces[index], "invalid side")
    if not supports("store") then return nil, "database unavailable" end
    local slot = h.slot(target)
    require("oc1.computer")._waitForDatabase(database)
    return query("store", face, database, slot)
  end
  function api.scanUndergroundFluids()
    if not supports("scanUndergroundFluids") then return nil, "underground scan unavailable" end
    return query("scanUndergroundFluids")
  end
  function api.scan(x, z, y, width, depth, height, options)
    -- OC1 takes x, z, y. A bare (x, z) request is a vertical column.
    if type(y) ~= "number" then
      options, y, width, depth, height = y, -32, 1, 1, 64
    end
    local function range(start, extent)
      start = h.integer(start, "coordinate")
      extent = h.integer(extent, "size")
      if start < -32 or start > 32 or extent < -63 or extent > 64 then
        error("location out of bounds", 3)
      end
      local last = start + extent - 1
      if last < -32 or last > 32 then error("location out of bounds", 3) end
      return math.min(start, last), math.abs(last-start) + 1
    end
    x, width = range(x, width)
    y, height = range(y, height)
    z, depth = range(z, depth)
    if width*depth*height > 64 then error("volume too large (maximum is 64)", 2) end
    local ignore = options == true or (type(options) == "table" and options.includeReplaceable == false)
    return query("scanArea", x, z, y, width, depth, height, ignore)
  end
end

local function crafting(api, call, robot, h)
  function api.craft(amount)
    local crafted = call("craft", h.count(amount))
    return crafted > 0, crafted
  end
end

local function robotComponent(call, modules, h, moduleSupports)
  local supports = moduleSupports.robot
  local robot = {call=call}
  local api = {}
  local size
  function api.inventorySize()
    size = size or call("getInventorySize")
    return size
  end
  function robot.index(n)
    if n == nil then return call("getSelectedSlot") end
    return h.slot(n, api.inventorySize())
  end
  function robot.stack(n) return h.item(call("getStackInSlot", robot.index(n))) end
  function api.name() return call("getName") end
  function api.getLightColor() return call("getStatusColor") end
  function api.setLightColor(color)
    call("setStatusColor", h.integer(color, "color") & 0xffffff)
    return api.getLightColor()
  end
  function api.move(index)
    if not movement[index] then error("invalid direction", 2) end
    return action(call, "queueMove", movement[index])
  end
  function api.turn(clockwise)
    if type(clockwise) ~= "boolean" then error("expected boolean", 2) end
    return action(call, "queueTurn", clockwise and "right" or "left")
  end
  function api.detect(index)
    if supports("detectBlock") then
      local info = call("detectBlock", h.side(index, true))
      return info.blocked, info.kind
    end
    local kind = call("detect", h.side(index, true))
    if kind == "fluid" then return false, "liquid" end
    return kind ~= "air", kind
  end
  function api.select(n)
    if n == nil then return robot.index() + 1 end
    return call("setSelectedSlot", robot.index(n)) + 1
  end
  function api.count(n)
    local stack = robot.stack(n)
    return stack and stack.size or 0
  end
  function api.space(n)
    local stack = robot.stack(n)
    return stack and math.max(0, math.min(64, stack.maxSize) - stack.size) or 64
  end
  function api.compareTo(n, nbt)
    return call("compareTo", h.slot(n, api.inventorySize()), not not nbt)
  end
  function api.transferTo(n, amount)
    return call("transferTo", h.slot(n, api.inventorySize()), h.count(amount))
  end
  function api.compare(index, fuzzy)
    if supports("compareBlock") then return call("compareBlock", h.side(index, true), not not fuzzy) end
    if not modules.scanner then return nil, "no scanner module" end
    local stack = robot.stack()
    if not stack then return false end
    local info = modules.scanner("inspect", h.side(index, true))
    return (info.name or info.block) == stack.name and (fuzzy == true or info.metadata == stack.damage)
  end
  function api.suck(index, amount)
    if not modules.inventory_operations then return nil, "no inventory operations module" end
    local moved = modules.inventory_operations("take", h.count(amount), h.side(index, true))
    return moved > 0 and moved or false
  end
  function api.drop(index, amount)
    if not modules.inventory_operations then return nil, "no inventory operations module" end
    local moved = modules.inventory_operations("drop", h.count(amount), h.side(index, true))
    return moved > 0
  end
  function api.durability()
    if supports("getToolDurability") then
      local result = call("getToolDurability")
      if result and type(result.durability) == "number" then return result.durability end
      return nil, result and result.reason or "tool cannot be damaged"
    end
    -- Older OC2 hosts only expose the vanilla damage fields.
    local tool = supports("getEquippedTool") and h.item(call("getEquippedTool"))
    local stack = tool or robot.stack()
    if not stack then return nil, "no tool equipped" end
    if stack.maxDamage <= 0 then return nil, "tool cannot be damaged" end
    return math.max(0, 1 - stack.damage / stack.maxDamage)
  end
  for method, operation in pairs(actionNames) do
    api[method] = function(index, face, sneaky, duration)
      if not modules.block_operations then return nil, "no block operations module" end
      local side = h.side(index, true)
      if face ~= nil and not faces[face] then error("invalid side", 2) end
      if duration and duration > 0 then return false, "unsupported interaction duration" end
      local ok
      if moduleSupports.block_operations(operation .. "On") then
        ok = modules.block_operations(operation .. "On", side, face or -1, not not sneaky)
      else
        if face ~= nil and face ~= index then return false, "unsupported face" end
        if sneaky then return false, "unsupported interaction" end
        ok = modules.block_operations(operation, side)
      end
      if method == "place" then return ok end
      if ok then return true, method == "swing" and "block" or "item_used" end
      return false
    end
  end

  -- An OC2 robot always has one internal tank. Its tank operations module
  -- controls transfers to the world and to the item in the selected slot.
  function api.tankCount() return 1 end
  function api.selectTank(n)
    if n ~= nil then h.slot(n, 1) end
    return 1
  end
  function api.tankLevel(n)
    api.selectTank(n)
    local value = h.fluid(call("getFluid"))
    return value and value.amount or 0
  end
  function api.tankSpace(n) return call("getTankCapacity") - api.tankLevel(n) end
  function api.compareFluidTo(n)
    h.slot(n, 1)
    return true
  end
  function api.transferFluidTo(n, amount)
    h.slot(n, 1)
    h.count(amount, true)
    return true
  end
  function api.compareFluid(index, n)
    local operations = modules.tank_operations
    if not operations then return nil, "no tank operations module" end
    local contents = h.fluid(call("getFluid"))
    if not contents then return false end
    local direction = h.side(index, true)
    local count = operations("getFluidTankCount", direction)
    local first = n ~= nil and h.slot(n, count)
    for i=first or 0, first or count-1 do
      local value = h.fluid(operations("getFluidInTank", i, direction))
      if value and contents.name == value.name then return true end
    end
    return false
  end
  for _, method in ipairs({"drain", "fill"}) do
    api[method] = function(index, amount)
      if not modules.tank_operations then return nil, "no tank operations module" end
      local moved = modules.tank_operations(method, h.count(amount, true), h.side(index, true))
      return moved > 0, moved
    end
  end
  robot.api = api
  return robot
end

local providers = {
  inventory_operations={"inventory_controller", inventoryController},
  tank_operations={"tank_controller", tankController},
  crafting={"crafting", crafting},
  scanner={"geolyzer", geolyzer}
}

return function(add, modules, hardware, helpers, supports)
  local robot = robotComponent(modules.robot, modules, helpers, supports)
  for _, device in ipairs(hardware) do
    local provider = providers[device.name]
    if device.name == "robot" then
      add(device.id, "robot", robot.api)
    elseif provider then
      local api = {}
      provider[2](api, device.call, robot, helpers, device.supports)
      add(device.id, provider[1], api)
    end
  end
end
