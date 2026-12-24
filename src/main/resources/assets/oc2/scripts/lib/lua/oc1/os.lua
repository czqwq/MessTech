-- SPDX-License-Identifier: MIT
-- Inherit the guest's time and locale functions without changing its global os table.
local compat = setmetatable({}, {__index = os})
local defaults = {TMP = "/tmp", TMPDIR = "/tmp", PWD = "/", HOME = "/",
  PATH = "/bin:/mnt/builtin/bin:.", SHELL = "/bin/sh", LS_COLORS = "di=34:ln=36:fi=0"}
local localVars = {}
-- OpenOS looks up aliases and variables through process.info().data. Coroutines
-- of one process share that record. A child shell can make private copies.
local contexts = setmetatable({}, {__mode = "k"})

function compat._context()
  return contexts[coroutine.running()]
end

function compat._bind(co, data)
  contexts[co] = data
end

function compat._child()
  local parent = compat._context()
  if not parent then return {} end
  -- A detached job needs its inherited tables, not its parent's open handles.
  return setmetatable({}, {__index = {vars = parent.vars, aliases = parent.aliases}})
end

-- OpenOS tools use POSIX date shorthand even on Lua builds whose C library
-- only exposes the ISO C specifiers. Match the entire pair so %%T stays literal.
local formats = {T = "%H:%M:%S", R = "%H:%M", F = "%Y-%m-%d", D = "%m/%d/%y",
  r = "%I:%M:%S %p", h = "%b", n = "\n", t = "\t"}
function compat.date(pattern, time)
  if pattern then pattern = pattern:gsub("%%(.)", formats) end
  return os.date(pattern, time)
end

function compat.getenv(name)
  local data = compat._context()
  local vars = data and data.vars
  if vars then
    if name == nil then return vars end
    if name == "#" then return #vars end
    return vars[name]
  end
  if name == nil then
    local vars = {}
    for key, value in pairs(defaults) do vars[key] = value end
    for key, value in pairs(os.setenv and os.getenv() or localVars) do vars[key] = value end
    -- The kernel also exposes terminal settings outside OpenOS II's vars table.
    if os.setenv then
      for _, key in ipairs({"TERM", "COLUMNS", "LINES"}) do vars[key] = os.getenv(key) end
    end
    return vars
  end
  if name == "#" then return #compat.getenv() end
  local key = os.setenv and name or tostring(name)
  return localVars[name] or os.getenv(key) or defaults[name]
end

function compat.setenv(name, value)
  require("oc1.check")(1, name, "string", "number")
  if value ~= nil then value = tostring(value) end
  local data = compat._context()
  if data and data.vars then data.vars[name] = value
  elseif os.setenv then os.setenv(name, value)
  else localVars[name] = value end
  return value
end

function compat.sleep(seconds)
  local computer, event = require("oc1.computer"), require("oc1.event")
  local deadline = computer.uptime() + (seconds or 0)
  repeat
    event.pull(math.max(0, deadline - computer.uptime()))
  until computer.uptime() >= deadline
end

function compat.execute(command)
  if not command then return true end
  return require("oc1.shell").execute(command)
end

function compat.exit(code)
  -- Preserve the OpenOS II launcher and pipe exit convention.
  error({exit = code == nil or code, reason = "terminated", code = code}, 0)
end

function compat.tmpname()
  local fs = require("oc1.filesystem")
  local tmp = compat.getenv("TMPDIR")
  if not fs.isDirectory(tmp) then
    local made, err = fs.makeDirectory(tmp)
    if not made then return nil, err end
  end
  for _ = 1, 10 do
    local candidate = fs.concat(tmp, tostring(math.random(1, 0x7fffffff)))
    if not fs.exists(candidate) then return candidate end
  end
  return nil, "cannot allocate a temporary file"
end

function compat.remove(path)
  return require("oc1.filesystem").remove(require("oc1.shell").resolve(path))
end

function compat.rename(from, to)
  local shell = require("oc1.shell")
  return require("oc1.filesystem").rename(shell.resolve(from), shell.resolve(to))
end

return compat
