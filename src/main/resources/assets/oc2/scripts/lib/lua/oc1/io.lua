-- SPDX-License-Identifier: MIT
-- Adapt OC1 I/O in the compatibility environment only. The OpenOS II shell
-- swaps system.streams() for each pipeline stage and background process.
local compat = {}
local fallback = {}
local processes = setmetatable({}, {__mode = "k"})
local wrapped = setmetatable({}, {__mode = "kv"})

local function current()
  local system = package.loaded.system
  if system and system.streams then return system.streams() end
  return fallback
end

local function process(state)
  local owner = state.process or state
  local context = processes[owner]
  if not context then
    context = {files = {}, descriptors = {}}
    processes[owner] = context
  end
  return context
end

-- Called by the launcher on normal exit, errors and interrupts. In particular,
-- a program that calls os.exit() still needs its pending buffered writes.
local function closeBuffers(state, context)
  -- OpenOS II owns the cleanup callbacks for io.popen and native redirects.
  if context.depth then context.restore(context.depth, table.unpack(context.original, 1, 3)) end
  if context.original then
    state.input, state.output, state.errors = table.unpack(context.original, 1, 3)
  end
  local failure
  for file in pairs(context.files) do
    if not file.closed then
      local ok, closed, reason = pcall(file.close, file)
      if not ok or not closed then failure = failure or (ok and reason or closed) or "failed to close file" end
    end
  end
  if failure then
    local errors = state.errors or io.stderr
    pcall(errors.write, errors, "oc1: ", tostring(failure), "\n")
  end
end

function compat._restore(scope)
  local state = current()
  local owner = state.process or state
  local context = processes[owner]
  if scope and context ~= scope then return end
  if context then closeBuffers(state, context) end
  local fs = package.loaded["oc1.filesystem"]
  if fs and fs._restore then fs._restore() end
  processes[owner] = context and context.parent
end

-- A nested OC1 command runs inside the same OpenOS II process. Give its
-- raw filesystem streams the same lifetime as its own buffered files.
function compat._scope()
  local state = current()
  local context = processes[state.process or state]
  if context and context.parent then return context end
end

function compat.open(path, mode)
  local name = require("oc1.shell").resolve(path)
  local stream, reason = require("oc1.filesystem").open(name, mode)
  if not stream then return nil, reason end
  local file = require("oc1.buffer").new(mode, stream)
  file.registry = process(current()).files
  file.registry[file] = true
  return file
end

local Standard = {}
Standard.__index = Standard
Standard.__metatable = "file"

function Standard:write(...)
  if self.tty then
    local output = {}
    for i = 1, select("#", ...) do output[i] = tostring((select(i, ...))) end
    require("oc1.term").write(table.concat(output))
  else
    local ok, err = self.stream:write(...)
    if not ok then return nil, err end
  end
  return self
end

function Standard:readLine(chop)
  local line
  if self.tty then
    -- OpenOS sh stores its history and completion callback in tty.window.cursor.
    line = require("oc1.term").stream.read()
  else
    line = self.stream:read("*L")
  end
  if line and chop then return (line:gsub("\r?\n$", "")) end
  return line
end

function Standard:read(...)
  if select("#", ...) == 0 then return self:readLine(true) end
  if select("#", ...) == 1 then
    local format = ...
    if format == "l" or format == "*l" then return self:readLine(true) end
    if format == "L" or format == "*L" then return self:readLine(false) end
  end
  return self.stream:read(...)
end

function Standard:lines(...)
  local formats = table.pack(...)
  return function() return self:read(table.unpack(formats, 1, formats.n)) end
end

function Standard:flush() return self.stream:flush() end
function Standard:seek(...) return self.stream:seek(...) end
function Standard:setvbuf(...) return self.stream:setvbuf(...) end
-- Standard descriptors belong to the shell, not the current OC1 program.
function Standard:close() return true end
Standard.__close = Standard.close

local function expose(stream)
  if not stream or getmetatable(stream) == "file" then return stream end
  if not wrapped[stream] then
    local term = package.loaded.term
    local tty = term and term.isTerminal and term.isTerminal(stream) or false
    wrapped[stream] = setmetatable({stream = stream, tty = tty}, Standard)
  end
  return wrapped[stream]
end

function compat.stream(fd, file, mode)
  assert(math.tointeger(fd) and fd >= 0, "expected a nonnegative file descriptor")
  local state = current()
  if file then
    if type(file) == "string" then
      file = assert(compat.open(file, mode))
    end
    if type(file) == "table" and file.stream and wrapped[file.stream] == file then
      file = file.stream
    end
    local context = process(state)
    if fd < 3 and not context.original then
      context.original = {state.input, state.output, state.errors}
    end
    if fd == 0 then
      state.input = file
    elseif fd == 1 then
      state.output = file
    elseif fd == 2 then
      state.errors = file
    else
      context.descriptors[fd] = file
    end
  end
  if fd == 0 then return expose(state.input or io.stdin) end
  if fd == 1 then return expose(state.output or io.stdout) end
  if fd == 2 then return expose(state.errors or io.stderr) end
  return process(state).descriptors[fd]
end

function compat.input(file) return compat.stream(0, file, "r") end
function compat.output(file) return compat.stream(1, file, "w") end
function compat.error(file) return compat.stream(2, file, "w") end
function compat.close(file) return (file or compat.output()):close() end
function compat.flush() return compat.output():flush() end
function compat.read(...) return compat.input():read(...) end
function compat.write(...) return compat.output():write(...) end

function compat.print(...)
  local parts = {}
  for i = 1, select("#", ...) do parts[i] = tostring((select(i, ...))) end
  compat.write(table.concat(parts, "\t"), "\n")
end

function compat.lines(path, ...)
  if path == nil then return compat.input():lines(...) end
  local file = assert(compat.open(path, "r"))
  local formats = table.pack(...)
  return function()
    local values = table.pack(file:read(table.unpack(formats, 1, formats.n)))
    if values[1] == nil then
      file:close()
      if values[2] then error(values[2]) end
    end
    return table.unpack(values, 1, values.n)
  end, nil, nil, file
end

function compat.tmpfile()
  local name, reason = require("oc1.os").tmpname()
  if not name then return nil, reason end
  return compat.open(name, "a")
end

function compat.popen(command, mode)
  if not io.popen then return nil, "pipes are unavailable" end
  return io.popen(command, mode)
end

function compat.type(object)
  if getmetatable(object) == "file" then return object.closed and "closed file" or "file" end
  return io.type(object)
end

local dup = {__metatable = "file"}
function dup:__close() self.closed = true return true end
function dup.__index(file, key)
  if key == "close" then return dup.__close end
  local value = file.fd[key]
  if type(value) ~= "function" then return value end
  return function(self, ...)
    if self.closed then return nil, "file is closed" end
    if key == "write" or key == "flush" then
      local result, reason = value(self.fd, ...)
      if result == self.fd then return self end
      return result, reason
    end
    return value(self.fd, ...)
  end
end

function compat.dup(file)
  return setmetatable({fd = file, closed = false}, dup)
end

function compat._push()
  local state = current()
  local parent = process(state)
  local child = {parent = parent, files = {}, descriptors = {},
    original = {state.input, state.output, state.errors}}
  child.restore = package.loaded.shell and package.loaded.shell.restore
  if child.restore then child.depth = child.restore() end
  local function duplicate(file)
    local copy = compat.dup(file)
    child.files[copy] = true
    return copy
  end
  for fd, file in pairs(parent.descriptors) do child.descriptors[fd] = duplicate(file) end
  -- Keep the guest terminal and pipes as-is: expose() already protects
  -- them from close(). OC1 redirections need independent descriptors.
  local function inherit(file)
    if getmetatable(file) == "file" then return duplicate(file) end
    return file
  end
  state.input, state.output, state.errors = inherit(state.input), inherit(state.output), inherit(state.errors)
  processes[state.process or state] = child
  return child
end

return setmetatable(compat, {__index = function(_, key)
  if key == "stdin" then return compat.input() end
  if key == "stdout" then return compat.output() end
  if key == "stderr" then return compat.error() end
end})
