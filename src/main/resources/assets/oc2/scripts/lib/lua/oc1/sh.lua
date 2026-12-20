-- SPDX-License-Identifier: MIT
-- OC1's public shell functions. OpenOS II still parses command lines and pipes.
local shell = require("oc1.shell")
local env = require("oc1.os")
local sh = {internal = {}}

function sh.getLastExitCode()
  return require("oc1.computer")._state().exitCode or 0
end

function sh.internal.command_result_as_code(value)
  if value == true or value == nil then return 0 end
  if value == false then return 1 end
  return type(value) == "number" and value or 2
end

function sh.internal.command_passed(value)
  return sh.internal.command_result_as_code(value) == 0
end

function sh.expand(input)
  local function value(name)
    if name == "?" then return tostring(sh.getLastExitCode()) end
    return env.getenv(name) or ""
  end
  return (input:gsub("%$([_%w%?]+)", value):gsub("%${([_%w%?]+)}", value))
end

function sh.execute(environment, command, ...)
  if command:match("^%s*#") then return true, 0 end
  return shell.execute(command, environment, ...)
end

return sh
