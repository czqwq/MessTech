-- SPDX-License-Identifier: MIT
-- OpenOS II shares one Lua heap across jobs. A collection triggered only by a
-- failed allocation can come too late for the native JSON and I/O buffers.
-- Reclaim discarded scans and replies before starting another operation.
local kernel = rawget(_G, "computer")
local available = kernel and kernel.freeMemory
if not available then return function() end end

local reserve = 256 * 1024
local interval = 32 * 1024
local nextAt = reserve

return function()
  local free = available()
  if free < nextAt and collectgarbage("isrunning") then
    collectgarbage("collect")
    free = available()
    -- If the working set itself is large, avoid collecting on every call.
    nextAt = math.min(reserve, free - interval)
  elseif nextAt < reserve and free - interval > nextAt then
    nextAt = math.min(reserve, free - interval)
  end
end
