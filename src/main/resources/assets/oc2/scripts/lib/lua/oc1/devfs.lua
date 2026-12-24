-- SPDX-License-Identifier: MIT
-- Device lookup for OpenOS label.lua. The guest kernel owns its /dev tree.
local check = require("oc1.check")
local component = require("component")
local fs = require("oc1.filesystem")
local devfs = {}
local labels = {}

function devfs.getDeviceLabel(proxy)
  check(1, proxy, "table")
  if labels[proxy.address] then return labels[proxy.address] end
  if proxy.getLabel then return proxy.getLabel() end
end

function devfs.setDeviceLabel(proxy, label)
  check(1, proxy, "table")
  check(2, label, "string", "nil")
  if proxy.setLabel then return proxy.setLabel(label) end
  -- Unlike OpenOS udev rules these aliases live only until the VM reboots.
  if not proxy.address then return nil, "no such device" end
  labels[proxy.address] = label
end

local function lookup(path)
  local id = path:match("^by%-address/([^/]+)/device$")
  if id then return component.proxy(id) end
  local kind, number = path:match("^by%-type/([^/]+)/(%d+)/device$")
  local label = path:match("^by%-label/([^/]+)/device$")
  if not (kind or label) then return nil, "not a device" end

  -- OpenOS numbers devices of a type from zero with the primary first.
  local addresses = {}
  for address in component.list(kind, true) do
    addresses[#addresses + 1] = address
  end
  table.sort(addresses)
  if kind and #addresses > 0 then
    local primary = component.getPrimary(kind).address
    local n = tonumber(number)
    if n == 0 then return component.proxy(primary) end
    for _, address in ipairs(addresses) do
      if address ~= primary then
        n = n - 1
        if n == 0 then return component.proxy(address) end
      end
    end
  elseif label then
    for _, address in ipairs(addresses) do
      local proxy = component.proxy(address)
      if proxy and devfs.getDeviceLabel(proxy) == label then return proxy end
    end
  end
  return nil, "no such device"
end

function devfs.getDevice(path)
  check(1, path, "string")
  local full = require("oc1.shell").resolve(path)
  local device = full:match("^/dev/components/(.+)$")
  if device then return lookup(device) end
  local real, reason = fs.realPath(full)
  if not real then return nil, reason end
  if real:find("^/dev/") then return nil, "not a device" end
  if not fs.exists(real) then return nil, "no such device" end
  return fs.get(real)
end

return devfs
