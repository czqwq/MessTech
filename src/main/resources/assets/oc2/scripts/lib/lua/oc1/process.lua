-- SPDX-License-Identifier: MIT
-- A process table belongs to one OC1 environment. Keep the native OpenOS II
-- scheduler, its resume function and its global coroutine library untouched.
local computer = require("oc1.computer")
local shell = require("oc1.shell")
local runtime = require("oc1.os")
local check = require("oc1.check")

return function(env)
  local process = {list = {}, internal = {}}
  local instances = setmetatable({}, {__mode = "k"})
  local root = coroutine.running()
  local path = env.arg and env.arg[0] or "oc1"
  local data = runtime._context() or {}
  runtime._bind(root, data)
  if not data.vars or not data.aliases then shell.prime() end
  data.handles, data.handlers = {}, env.require("event").handlers
  data.io = {[0] = env.io.stdin, env.io.stdout, env.io.stderr}
  data.coroutine_handler = env.coroutine
  local main = {path = path, command = path, env = env, data = data}
  process.list[root] = main
  local state = computer._state()
  state.processes = state.processes or {}
  state.processes[process] = true

  function process.findProcess(co)
    if not co then return process.findProcess(coroutine.running()) or main end
    return process.list[co] or instances[co]
  end

  function env.coroutine.create(fn, standalone)
    local co = coroutine.create(fn)
    if not standalone then
      instances[co] = process.findProcess()
      runtime._bind(co, instances[co].data)
    end
    return co
  end

  function process.info(level)
    check(1, level, "number", "thread", "nil")
    local p
    if type(level) == "thread" then
      p = process.findProcess(level)
    else
      p = process.findProcess()
      for _ = 2, level or 1 do p = p and p.parent end
    end
    if p then return {path = p.path, env = p.env, command = p.command, data = p.data} end
  end

  function process.running(level)
    local p = process.info(level)
    if p then return p.path, p.env, p.command end
  end

  function process.removeHandle(handle, proc)
    local handles = (proc or process.findProcess()).data.handles
    for i, h in ipairs(handles) do
      if h == handle then return table.remove(handles, i) end
    end
  end

  function process.addHandle(handle, proc)
    proc = proc or process.findProcess()
    table.insert(proc.data.handles, handle)
    local close = handle.close
    if close then
      function handle:close(...)
        self.close = close
        process.removeHandle(self, proc)
        return close(self, ...)
      end
    end
    return handle
  end

  function process.internal.close(co, result)
    local p = process.list[co]
    if not p then return end
    process.list[co] = nil
    p.data.result = result
    while #p.data.handles > 0 do
      local h = table.remove(p.data.handles)
      if h.close then pcall(h.close, h) end
    end
    runtime._bind(co, nil)
  end

  local guard = {__close = function(self) process.internal.close(self.co, self.result) end}
  function process.load(program, target, init, name)
    check(1, program, "string", "function")
    check(2, target, "table", "nil")
    check(3, init, "function", "nil")
    check(4, name, "string", "nil")
    assert(type(program) == "string" or not target, "process cannot load function environments")
    local parent = process.findProcess()
    target = target or parent.env
    local function run(...)
      local fn = program
      if type(program) == "string" then
        if program == "/bin/sh" or program == "/bin/sh.lua" then
          fn = shell.getShell()
        else
          local file = assert(shell.resolve(program, "lua"))
          fn = assert(env.loadfile(file, "bt", target))
        end
      end
      if init then return fn(init(...)) end
      return fn(...)
    end
    local co = coroutine.create(function(...)
      local active <close> = setmetatable({co = coroutine.running()}, guard)
      local result = table.pack(pcall(run, ...))
      active.result = result
      if result[1] then return table.unpack(result, 2, result.n) end
      local err = result[2]
      if type(err) == "table" and err.reason == "terminated" then return err.code or 0 end
      env.io.stderr:write(tostring(err), "\n")
      return 128
    end)
    process.list[co] = {
      path = program, command = name or tostring(program), env = target, parent = parent,
      data = setmetatable({handles = {}}, {__index = parent.data})
    }
    runtime._bind(co, process.list[co].data)
    return co
  end

  function process.internal.continue(co, ...)
    local args = table.pack(...)
    while coroutine.status(co) ~= "dead" do
      local result = table.pack(coroutine.resume(co, table.unpack(args, 1, args.n)))
      if not result[1] then error(result[2], 0) end
      if coroutine.status(co) == "dead" then return table.unpack(result, 2, result.n) end
      args = table.pack(coroutine.yield(table.unpack(result, 2, result.n)))
    end
  end

  function process._restore()
    state.processes[process] = nil
    for co in pairs(process.list) do
      if co ~= root then
        if coroutine.status(co) == "suspended" then coroutine.close(co) end
        process.internal.close(co)
      end
    end
    process.internal.close(root)
  end
  return process
end
