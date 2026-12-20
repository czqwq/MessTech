-- SPDX-License-Identifier: MIT
-- OpenComputers' robot library exposes actions as plain functions. Leave the
-- OC2 robot module in place so both libraries can coexist in one OpenOS II VM.
local sides = require("sides")
local api = {}

local function component()
  return require("component").robot
end

function api.level()
  local bus = require("component")
  if bus.isAvailable("experience") then return bus.experience.level() end
  return 0
end

for _, name in ipairs({
  "name", "getLightColor", "setLightColor", "durability", "inventorySize",
  "select", "count", "space", "compareTo", "transferTo", "tankCount", "selectTank",
  "tankLevel", "tankSpace", "compareFluidTo", "transferFluidTo"
}) do
  api[name] = function(...) return component()[name](...) end
end

for suffix, index in pairs({[""]=sides.front, Up=sides.up, Down=sides.down}) do
  for _, name in ipairs({
    "detect", "compare", "drop", "place", "suck", "swing", "use", "compareFluid", "drain", "fill"
  }) do
    api[name .. suffix] = function(...) return component()[name](index, ...) end
  end
end

for name, index in pairs({forward=sides.front, back=sides.back, up=sides.up, down=sides.down}) do
  api[name] = function() return component().move(index) end
end
function api.turnLeft() return component().turn(false) end
function api.turnRight() return component().turn(true) end
function api.turnAround()
  local ok, reason = api.turnRight()
  if not ok then return ok, reason end
  return api.turnRight()
end

return api
