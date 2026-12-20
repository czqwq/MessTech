-- SPDX-License-Identifier: MIT
-- Register the virtual computer under the machine UUID, not the shared SYSTEM device UUID.
return function(add, devices, list, hostId)
  local computer = require("oc1.computer")
  computer._attach(devices, list, hostId)
  add(hostId, "computer", {
    start = function() return false end, -- The program calling this is already running.
    stop = function() return computer.shutdown(false) end,
    isRunning = computer.isRunning,
    beep = computer.beep,
    getDeviceInfo = computer.getDeviceInfo,
    getProgramLocations = computer.getProgramLocations
  })
end
