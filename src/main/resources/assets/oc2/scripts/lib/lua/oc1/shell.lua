-- SPDX-License-Identifier: MIT
-- Keep the native OpenOS II shell intact: its exit codes and aliases have
-- different types than the OpenOS 1 library exposed here.
local fs = require("oc1.filesystem")
local env = require("oc1.os")
local shell = {}
local fallbackAliases = {}

function shell.parse(...)
  local args, opts, done = {}, {}, false
  for i = 1, select("#", ...) do
    local arg = select(i, ...)
    if done or type(arg) ~= "string" or arg == "-" or arg:sub(1, 1) ~= "-" then
      args[#args + 1] = arg
    elseif arg == "--" then
      done = true
    elseif arg:sub(1, 2) == "--" then
      local key, value = arg:match("^%-%-(.-)=(.*)$")
      if key then opts[key] = value else opts[arg:sub(3)] = true end
    else
      for flag in arg:sub(2):gmatch("[^\128-\191][\128-\191]*") do opts[flag] = true end
    end
  end
  return args, opts
end

function shell.getWorkingDirectory() return env.getenv("PWD") or "/" end
function shell.getPath() return env.getenv("PATH") or "" end
function shell.setPath(path) env.setenv("PATH", path) end

function shell.resolve(path, ext)
  local function absolute(p)
    if p:sub(1, 1) == "/" then return fs.canonical(p) end
    return fs.concat(shell.getWorkingDirectory(), p)
  end
  if not ext then return absolute(path) end
  local name = fs.name(path)
  if not name then return nil, "file not found" end
  local dirs = path:find("[/\\]") and fs.path(absolute(path)) or shell.getPath()
  for dir in dirs:gmatch("[^:]+") do
    local candidate = fs.concat(absolute(dir), name)
    if not fs.exists(candidate) then candidate = candidate .. "." .. ext end
    if fs.exists(candidate) and not fs.isDirectory(candidate) then return candidate end
  end
  return nil, "file not found"
end

function shell.setWorkingDirectory(path)
  local dir = shell.resolve(path)
  if not fs.isDirectory(dir) then return nil, "not a directory" end
  env.setenv("PWD", dir)
  return true
end

local function aliases()
  local data = env._context()
  if data and data.aliases then return data.aliases end
  local native = package.loaded.shell
  if native and type(native.aliases) == "table" then return native.aliases end
  return fallbackAliases
end

-- Copy inherited tables once, just as a new OpenOS shell does. Ordinary
-- programs in that shell may still set an alias or export a variable for it.
function shell.prime()
  local data = env._context()
  if not data then
    data = {}
    env._bind(coroutine.running(), data)
  end
  local function inherit(key, source)
    if rawget(data, key) then return end
    local own = {}
    for k, v in pairs(source) do own[k] = v end
    data[key] = own
  end
  inherit("vars", env.getenv())
  inherit("aliases", aliases())
end

function shell.aliases() return pairs(aliases()) end
function shell.getAlias(name) return aliases()[name] end
function shell.setAlias(name, value)
  local check = require("oc1.check")
  check(1, name, "string")
  check(2, value, "string", "nil")
  aliases()[name] = value
end

-- Parse simple Lua invocations in the OC1 environment. Leave redirects,
-- expansions, pipes, control operators and built-ins to the guest shell.
local function words(line)
  local argv, word, quote = {}, nil, nil
  local i = 1
  while i <= #line do
    local c = line:sub(i, i)
    if c == quote then
      quote = nil
    elseif c == "\\" and quote ~= "'" then
      i = i + 1
      if i > #line then return end
      word = (word or "") .. line:sub(i, i)
    elseif quote then
      if c == "$" and quote == '"' then return end
      word = word .. c
    elseif c == "'" or c == '"' then
      quote, word = c, word or ""
    elseif c:find("[\n;|&$<>*?%[]") or (c == "#" and not word) then
      return
    elseif c:match("%s") then
      if word then argv[#argv + 1], word = word, nil end
    else
      word = (word or "") .. c
    end
    i = i + 1
  end
  if quote then return end
  if word then argv[#argv + 1] = word end
  return argv
end

local child = {__close = function(self)
  if self.context then self.files._restore(self.context) end
  -- A disk may have been disconnected while the child was running.
  local dir = self.dir
  if self.mount and self.mount ~= fs.get(dir) then dir = "/" end
  if dir ~= shell.getWorkingDirectory() then env.setenv("PWD", dir) end
end}

function shell._execute(command, environment, ...)
  local native = package.loaded.shell
  -- Expand private aliases here. Passing them straight to OpenOS II would
  -- either lose the alias or run the target Lua script without OC1 modules.
  local seen = {}
  for _ = 1, 32 do
    local name, rest = command:match("^%s*(%S+)(.*)$")
    local alias = name and shell.getAlias(name)
    if not alias or seen[name] or native and native.aliases and native.aliases[name] == alias then break end
    seen[name], command = true, alias .. rest
  end
  local args = words(command)
  if args and args[1] and (seen[args[1]] or not shell.getAlias(args[1])) and
      not (native and native.builtins and native.builtins[args[1]]) then
    local path = shell.resolve(args[1], "lua")
    if path and not path:find("^/bin/") and not path:find("^/mnt/builtin/bin/") then
      local n = #args
      for i = 1, select("#", ...) do args[n + i] = select(i, ...) end
      local dir = shell.getWorkingDirectory()
      local scope <close> = setmetatable({files = require("oc1.io"), dir = dir,
        mount = fs._bound(dir) and fs.get(dir)}, child)
      scope.context = scope.files._push()
      local ok, code, reason = require("oc1.loader").run(path, environment,
        table.unpack(args, 2, n + select("#", ...)))
      if not ok then
        if type(code) ~= "table" or code.exit == nil then return 1, code end
        code = code.exit
      end
      if code == nil or code == true then code = 0 end
      return type(code) == "number" and code or 1, reason
    end
  end
  if not native or not native.subshell then return 127, "guest shell unavailable" end
  for i = 1, select("#", ...) do
    command = command .. " '" .. tostring((select(i, ...))):gsub("'", "'\\''") .. "'"
  end
  return native.subshell(command)
end

function shell.execute(command, environment, ...)
  local code, reason = shell._execute(command, environment, ...)
  require("oc1.computer")._state().exitCode = code
  return code == 0, reason
end

function shell.getShell()
  return function(environment, command, ...)
    return shell.execute(command, environment, ...)
  end
end

return shell
