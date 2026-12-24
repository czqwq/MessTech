-- SPDX-License-Identifier: MIT
-- In OpenOS II a process is a set of streams in a shared Lua VM. Install OC1
-- names in the script and its own required files, never in the guest globals.
local loader = {}
local aliases = {
  buffer = "oc1.buffer", computer = "oc1.computer", devfs = "oc1.devfs", event = "oc1.event",
  filesystem = "oc1.filesystem", io = "oc1.io", keyboard = "oc1.keyboard",
  os = "oc1.os", robot = "oc1.robot", shell = "oc1.shell", sh = "oc1.sh", term = "oc1.term",
  ["tools/transfer"] = "oc1.transfer", ["tools.transfer"] = "oc1.transfer",
  text = "oc1.text", thread = "oc1.thread", tty = "oc1.term", unicode = "oc1.unicode"
}
local unshadowed = {
  bit32 = true, colors = true, component = true, devices = true, note = true, system = true,
  nbt = true, serialization = true, sides = true, transforms = true, uuid = true,
  builtins = true, completion = true, cron = true, glob = true, jobs = true,
  medium = true, path = true, pipe = true, pretty = true, repl = true, streams = true, transfer = true
}

local function copy(t)
  local result = {}
  for key, value in pairs(t) do result[key] = value end
  return result
end

local function legacyMath()
  local lib = copy(math)
  lib.pow = function(x, y) return x ^ y end
  lib.atan2 = math.atan2 or math.atan
  lib.log10 = function(x) return math.log(x, 10) end
  lib.ldexp = function(x, n) return x * 2 ^ n end
  lib.frexp = math.frexp or function(x)
    if x == 0 or x ~= x or math.abs(x) == math.huge then return x, 0 end
    local mantissa, exponent = x * 1.0, 0
    while math.abs(mantissa) >= 1 do mantissa, exponent = mantissa / 2, exponent + 1 end
    while math.abs(mantissa) < 0.5 do mantissa, exponent = mantissa * 2, exponent - 1 end
    return mantissa, exponent
  end
  lib.sinh = function(x) return (math.exp(x) - math.exp(-x)) / 2 end
  lib.cosh = function(x) return (math.exp(x) + math.exp(-x)) / 2 end
  lib.tanh = function(x) return 2 / (1 + math.exp(-2 * x)) - 1 end
  return lib
end

-- package.searchpath is a C function in OpenOS II. Unlike loadfile it
-- resolves relative names from the root, not from the shell's PWD.
local kernel = rawget(_G, "fs")
local function absolute(path)
  if kernel and kernel.stat and path then return require("oc1.shell").resolve(path) end
  return path
end

local function bound(path)
  local fs = package.loaded["oc1.filesystem"]
  return path and fs and fs._bound(path) and fs
end

local function searchpath(name, path, sep, rep)
  if not (kernel and kernel.stat) then return package.searchpath(name, path, sep, rep) end
  sep, rep = sep or ".", rep or "/"
  if sep ~= "" then name = name:gsub(sep:gsub("(%W)", "%%%1"), function() return rep end) end
  local errors = {}
  for pattern in path:gmatch("[^;]+") do
    local file = absolute((pattern:gsub("%?", function() return name end)))
    local fs = bound(file)
    if fs then
      if fs.exists(file) and not fs.isDirectory(file) then return file end
    else
      local info = kernel.stat(file)
      if info and info.kind ~= "directory" then return file end
    end
    errors[#errors + 1] = "no file '" .. file .. "'"
  end
  return nil, table.concat(errors, "\n\t")
end

local function loadFromMount(fs, path, mode, target)
  -- Fetch first, as the Lua parser's reader cannot yield for an OC RPC.
  local file <close>, reason = fs.open(path, "rb")
  if not file then return nil, reason end
  local parts = {}
  while true do
    local bytes, err = file:read(2048)
    if err then return nil, err end
    if not bytes or #bytes == 0 then break end
    parts[#parts + 1] = bytes
  end
  local source = table.concat(parts):gsub("^\239\187\191", ""):gsub("^#[^\n]*", "")
  return load(source, "@" .. path, mode, target)
end

local function compatRequire(env, pkg)
  local inProgress = {}
  pkg.searchpath = searchpath
  pkg.searchers = {
    function(name) return pkg.preload[name] end,
    function(name)
      if aliases[name] or unshadowed[name] then
        return function() return require(aliases[name] or name) end
      end
      if name == "gpu" then return function() return require("component").gpu end end
      if name == "process" then return function() return require("oc1.process")(env) end end
      -- Native drivers must resolve their own dependencies in the real guest.
      if name:match("^oc[12]%.") or name:match("^posix%.") or name:match("^runtime%.") or name:match("^completion%.") then
        return function() return require(name) end
      end
      local path, reason = pkg.searchpath(name, pkg.path)
      if not path then return reason end
      return assert(env.loadfile(path)), path
    end
  }
  pkg.loaders = pkg.searchers
  function pkg.delay(lib, path)
    local mt = {}
    function mt.__index(t, key)
      mt.__index = nil
      env.dofile(path)
      return t[key]
    end
    if lib.internal then setmetatable(lib.internal, mt) end
    setmetatable(lib, mt)
  end
  return function(name)
    env.checkArg(1, name, "string")
    if pkg.loaded[name] ~= nil then return pkg.loaded[name] end
    if inProgress[name] then error("recursive require of '" .. name .. "'", 2) end
    local initializer, path
    for _, search in ipairs(pkg.searchers) do
      local fn, data = search(name)
      if type(fn) == "function" then initializer, path = fn, data break end
    end
    -- The guest also supplies preloaded kernel and C modules.
    initializer = initializer or require
    inProgress[name] = true
    local ok, value = pcall(initializer, name, path)
    inProgress[name] = nil
    if not ok then error(value, 2) end
    if value ~= nil then
      pkg.loaded[name] = value
    elseif pkg.loaded[name] == nil then
      pkg.loaded[name] = true
    end
    return pkg.loaded[name]
  end
end

function loader.environment(base)
  local env, pkg = {}, copy(package)
  pkg.loaded, pkg.preload = {}, {}
  pkg.path = "./?.lua;./?/init.lua;/home/lib/?.lua;/home/lib/?/init.lua;/usr/lib/?.lua;/usr/lib/?/init.lua;" .. package.path
  env.package, env.require = pkg, compatRequire(env, pkg)
  env._G, pkg.loaded._G, pkg.loaded.package = env, env, pkg
  env.checkArg, env.math = require("oc1.check"), legacyMath()
  env.table, env.string, env.coroutine = copy(table), copy(string), copy(coroutine)
  env.table.maxn = function(t)
    local n = 0
    for k in pairs(t) do if type(k) == "number" and k > n then n = k end end
    return n
  end
  env.unpack = table.unpack
  env.ipairs = function(t)
    local mt = getmetatable(t)
    if type(mt) == "table" and mt.__ipairs then return mt.__ipairs(t) end
    return ipairs(t)
  end
  env.load = function(input, name, mode, target)
    return load(input, name, mode or "bt", target or env)
  end
  env.loadstring = env.load
  env.loadfile = function(path, mode, target)
    local name = absolute(path)
    local fs = bound(name)
    if fs then return loadFromMount(fs, name, mode or "bt", target or env) end
    return loadfile(name, mode or "bt", target or env)
  end
  env.dofile = function(path) return assert(env.loadfile(path))() end
  for _, name in ipairs({"math", "table", "string", "coroutine"}) do pkg.loaded[name] = env[name] end
  env.os, env.io = env.require("os"), env.require("io")
  env.print = env.io.print
  local runtime = env.os
  -- The process library is lazy. Even before it is imported, plain Lua
  -- coroutines belong to their creator's shell and must not edit the guest.
  function env.coroutine.create(fn, standalone)
    local co = coroutine.create(fn)
    if not standalone then runtime._bind(co, runtime._context()) end
    return co
  end
  function env.coroutine.wrap(fn)
    env.checkArg(1, fn, "function")
    local data = runtime._context()
    return coroutine.wrap(function(...)
      runtime._bind(coroutine.running(), data)
      return fn(...)
    end)
  end
  for name, value in pairs(base or {}) do
    -- shell.execute(command, _ENV) inherits user globals. The parent's load
    -- and coroutine functions close over its own package and process tables.
    if name ~= "_G" and name ~= "package" and name ~= "require"
        and (base._G ~= base or rawget(env, name) == nil) then env[name] = value end
  end
  return setmetatable(env, {__index = function(t, name)
    if name == "component" or name == "computer" or name == "unicode" or name == "bit32" then
      local value = env.require(name)
      rawset(t, name, value)
      return value
    end
    return _G[name]
  end})
end

local cleanup = {__close = function(self)
  local process = self.loaded.process
  if process and process._restore then process._restore() end
  self.runtime._bind(self.co, self.previous)
end}

local function enter(env)
  local runtime = require("oc1.os")
  local guard = setmetatable({loaded = env.package.loaded, co = coroutine.running(),
    runtime = runtime, previous = runtime._context()}, cleanup)
  runtime._bind(guard.co, runtime._child())
  if not guard.previous then require("oc1.shell").prime() end
  return guard
end

function loader.repl()
  local env = loader.environment()
  local guard <close> = enter(env)
  return require("repl").run(env)
end

function loader.run(path, base, ...)
  local env = loader.environment(base)
  local guard <close> = enter(env)
  env.arg = {[0] = path, ...}
  local folder = absolute(path):match("^(.*[/])")
  if folder then env.package.path = folder .. "?.lua;" .. folder .. "?/init.lua;" .. env.package.path end
  local program, reason = env.loadfile(path)
  if not program then return false, reason end
  return pcall(program, ...)
end

function loader.restore()
  local files = package.loaded["oc1.io"]
  if files and files._restore then files._restore() end
  local term = package.loaded["oc1.term"] or package.loaded["oc1.keyboard"]
  if term and term._restore then term._restore() end
  local events = package.loaded["oc1.event"] or package.loaded["oc1.computer"]
  if events and events._restore then events._restore() end
end

return loader
