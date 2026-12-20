-- SPDX-License-Identifier: MIT
-- Announce the built-in terminal without allocating graphical buffers during
-- component discovery. An attached OpenComputers GPU has its own address.
local address = require("oc1.address")
local gpu, screen = {}, {}
local screenId, keyboardId

local function expose(callbacks, name, methods)
  for method in methods:gmatch("%S+") do
    callbacks[method] = function(...)
      local device = require("oc1.display")[name]
      return device[method](...)
    end
  end
end

expose(gpu, "gpu", [[
  getBackground setBackground getForeground setForeground getPaletteColor setPaletteColor
  getDepth maxDepth setDepth getResolution maxResolution setResolution getViewport setViewport
  get set fill copy bitblt buffers getActiveBuffer setActiveBuffer allocateBuffer getBufferSize
  freeBuffer freeAllBuffers totalMemory freeMemory
]])
expose(screen, "screen", "isOn turnOn turnOff")

function gpu.getScreen() return screenId end

function gpu.bind(id, reset)
  if id ~= screenId then return nil, "invalid screen address" end
  if reset ~= false then require("oc1.display").reset() end
  return true
end

function screen.getKeyboards() return {keyboardId} end
function screen.getAspectRatio() return 1, 1 end
function screen.isPrecise() return false end
function screen.setPrecise() return nil, "unsupported operation" end
function screen.isTouchModeInverted() return false end
function screen.setTouchModeInverted() return nil, "unsupported operation" end

return function(add, devices, list, hostId)
  screenId, keyboardId = address(hostId, "screen"), address(hostId, "keyboard")
  add(address(hostId, "gpu"), "gpu", gpu)
  add(screenId, "screen", screen)
  add(keyboardId, "keyboard", {})
end
