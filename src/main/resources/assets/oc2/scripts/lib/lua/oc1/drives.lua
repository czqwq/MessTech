-- SPDX-License-Identifier: MIT
return function(add, _, _, hostId)
  local mounts = require("oc1.volume").mounts(hostId)
  local roots = {}
  for path in pairs(mounts) do roots[#roots + 1] = path end
  table.sort(roots) -- Prefer the boot volume as component.filesystem.
  for _, path in ipairs(roots) do
    local record = mounts[path]
    local callbacks = {}
    for key, value in pairs(record.proxy) do
      if type(value) == "function" then callbacks[key] = value end
    end
    add(record.proxy.address, "filesystem", callbacks)
  end
end
