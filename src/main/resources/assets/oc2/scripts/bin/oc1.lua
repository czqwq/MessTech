-- SPDX-License-Identifier: MIT
local path = ...
if path == "-h" or path == "--help" then
  io.write("Usage: oc1 [script.lua [arg ...]]\nRuns an OpenComputers Lua script or opens a compatible prompt.\n")
  return 0
end

local loader = require("oc1.loader")
-- Also reset the terminal when interrupted by the shell or a guest power event.
local guard <close> = setmetatable({}, {__close = loader.restore})
if not path then
  require("repl").run(loader.environment())
  return
end
local ok, result = loader.run(path, nil, select(2, ...))
if not ok then error(result, 0) end
return result
