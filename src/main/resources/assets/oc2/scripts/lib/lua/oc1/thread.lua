-- SPDX-License-Identifier: MIT
-- Keep the OpenOS II scheduler in charge of waiting and stream selection.
-- OC1 adds per-thread event handlers, attachment and cooperative suspension.
local native = require("thread")
local system = require("system")
local check = require("oc1.check")
local computer = require("oc1.computer")
local event = require("oc1.event")
local runtime = require("oc1.os")
local thread, Thread = {}, {}
Thread.__index = Thread

local function link(state, parent)
  if state.parent then state.parent.children[state] = nil end
  state.parent = parent
  if parent then
    parent.children = parent.children or {}
    parent.children[state] = true
  end
end

function thread.current()
  return computer._state().thread
end

function Thread:status()
  if self.dead or self.native:status() == "dead" then return "dead" end
  return self.state.paused and "suspended" or "running"
end

function Thread:suspend()
  local status = self:status()
  if status ~= "running" then return nil, "cannot suspend " .. status .. " thread" end
  self.state.paused = true
  if self == thread.current() then computer._checkpoint(self.state) end
  return true
end

function Thread:resume()
  local status = self:status()
  if status ~= "suspended" then return nil, "cannot resume " .. status .. " thread" end
  self.state.paused = nil
  self.native.deadline = 0
  return true
end

function Thread:detach()
  link(self.state, nil)
  return self
end

function Thread:attach(parent)
  local state
  if parent == nil then
    state = computer._state()
  elseif getmetatable(parent) == Thread and parent:status() ~= "dead" then
    state = parent.state
  end
  if not state or self:status() == "dead" then
    return nil, "thread failed to attach, process not found"
  end
  local ancestor = state
  while ancestor do
    if ancestor == self.state then return nil, "cannot attach thread to itself" end
    ancestor = ancestor.parent
  end
  link(self.state, state)
  return self
end

local function finish(self)
  if self.dead then return end
  self.dead = true
  local parent = self.state.parent
  link(self.state, nil)
  -- Native kill closes the coroutine from the caller's context. Select only
  -- the child's streams while flushing its buffered descriptors and children.
  local old = system.streams(self.native.streams)
  if self.co and coroutine.status(self.co) == "suspended" then coroutine.close(self.co) end
  if self.co then runtime._bind(self.co, nil) end
  self.environment = nil
  local files = package.loaded["oc1.io"]
  if files then pcall(files._restore) end
  computer._restore()
  system.streams(old)
  self.state.thread, self.co = nil, nil
  if parent then computer._push(parent, "thread_exit") end
end

function Thread:kill()
  if self.dead then return end
  self.native:kill()
  -- An unstarted native thread has not installed its close guard yet.
  finish(self)
end

local guard = {__close = function(value) finish(value[1]) end}
local function run(self, fn, ...)
  local _ <close> = setmetatable({self}, guard)
  computer._checkpoint(self.state)
  self.co = coroutine.create(fn)
  runtime._bind(self.co, self.environment)
  coroutine.setBackground(self.co)
  local args = table.pack(...)
  while true do
    -- OpenOS II's coroutine.resume relays system-level waits and interrupts.
    -- A plain OC1 coroutine.yield(...) is instead shorthand for event.pull.
    local result = table.pack(coroutine.resume(self.co, table.unpack(args, 1, args.n)))
    if not result[1] then
      local reason = result[2]
      if type(reason) ~= "table" or reason.exit == nil then
        pcall(event.onError, "[thread] " .. tostring(reason))
      end
      return
    end
    if coroutine.status(self.co) == "dead" then return end
    args = table.pack(event.pull(table.unpack(result, 2, result.n)))
  end
end

function thread.create(fn, ...)
  check(1, fn, "function")
  local parent = computer._state()
  local self = setmetatable({environment = runtime._child()}, Thread)
  self.native = native.create(run, self, fn, ...)
  self.state = computer._state(self.native.streams)
  self.state.thread = self
  link(self.state, parent)
  -- Foreground creation in OpenOS runs up to the first blocking operation.
  -- Nested creations start at the next native scheduler turn.
  if not native.current() then computer._pump(parent) end
  return self
end

local function wait(threads, timeout, all)
  check(1, threads, "table")
  check(2, timeout, "number", "nil")
  local deadline = computer.uptime() + (timeout or math.huge)
  while true do
    local ready, running = false, false
    for _, task in ipairs(threads) do
      local status = task:status()
      if status == "running" then
        running = true
      else
        if status == "suspended" then task:kill() end
        ready = true
      end
    end
    if all and not running or not all and ready then return true end
    local remaining = deadline - computer.uptime()
    if remaining <= 0 then return nil, "thread join timed out" end
    event.pull(math.min(remaining, 0.05))
  end
end

function thread.waitForAny(threads, timeout) return wait(threads, timeout, false) end
function thread.waitForAll(threads, timeout) return wait(threads, timeout, true) end
function Thread:join(timeout) return wait({self}, timeout, true) end
Thread.close = Thread.join

return thread
