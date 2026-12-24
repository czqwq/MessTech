-- SPDX-License-Identifier: MIT
-- OpenComputers / OpenOS event semantics for an individual OpenOS II process.
local computer = require("oc1.computer")
local check = require("oc1.check")
local try = require("oc1.try")
local event = {push = computer.pushSignal, _restore = computer._restore}
local uptime = computer.uptime
local signalLimit = computer._signalLimit

local handlerMeta = {__call = function(_, timeout) return computer._rawPull(timeout) end}
local function handlers()
  local state = computer._state()
  if not state.handlers then state.handlers = setmetatable({}, handlerMeta) end
  return state.handlers
end

local function report(message)
  io.stderr:write("event: ", tostring(message), "\n")
end

-- Support the OpenOS handlers table and its raw pull hook without replacing
-- the shared scheduler's computer.pullSignal or event module.
setmetatable(event, {
  __index = function(_, key)
    if key == "handlers" then return handlers() end
    if key == "onError" then return computer._state().onError or report end
  end,
  __newindex = function(self, key, value)
    if key == "onError" then computer._state().onError = value else rawset(self, key, value) end
  end
})

function event.register(key, callback, interval, times, target)
  check(2, callback, "function")
  target = target or handlers()
  interval = interval or math.huge
  local id = 1
  while target[id] do id = id + 1 end
  target[id] = {
    key = key, callback = callback, interval = interval, times = times or 1,
    timeout = uptime() + interval
  }
  return id
end

function event.listen(name, callback)
  check(1, name, "string")
  check(2, callback, "function")
  for _, h in pairs(handlers()) do
    if h.key == name and h.callback == callback then return false end
  end
  return event.register(name, callback, math.huge, math.huge)
end

function event.ignore(name, callback)
  check(1, name, "string")
  check(2, callback, "function")
  local list = handlers()
  for id, h in pairs(list) do
    if h.key == name and h.callback == callback then
      list[id] = nil
      return true
    end
  end
  return false
end

function event.timer(interval, callback, times)
  check(1, interval, "number")
  check(2, callback, "function")
  check(3, times, "number", "nil")
  return event.register(false, callback, interval, times)
end

function event.cancel(id)
  check(1, id, "number")
  local list = handlers()
  if not list[id] then return false end
  list[id] = nil
  return true
end

local function fire(list, signal)
  local ready = {}
  local now = uptime()
  for id, h in pairs(list) do
    if now >= h.timeout or signal.n > 0 and (h.key == nil or h.key == signal[1]) then
      ready[#ready + 1] = {id, h}
    end
  end
  for _, pair in ipairs(ready) do
    local id, h = pair[1], pair[2]
    if list[id] == h then
      -- Remove one-shots before the callback. A callback can pull again,
      -- cancel someone else or reuse its own id for another registration.
      h.times = h.times - 1
      h.timeout = h.interval > 0 and h.timeout + h.interval or now + 0.001
      if h.times <= 0 then list[id] = nil end
      local ok, value = try(h.callback, table.unpack(signal, 1, signal.n))
      if not ok then
        pcall(event.onError, value)
      elseif value == false and list[id] == h then
        list[id] = nil
      end
    end
  end
end

function event._dispatch(timeout)
  check(1, timeout, "number", "nil")
  local deadline = uptime() + (timeout or math.huge)
  local list = handlers()
  repeat
    local wake = deadline
    for _, h in pairs(list) do wake = math.min(wake, h.timeout) end
    local signal = table.pack(list(math.max(0, wake - uptime())))
    fire(list, signal)
    if signal.n > 0 then return table.unpack(signal, 1, signal.n) end
  until uptime() >= deadline
end

function event.pullFiltered(timeout, filter)
  if type(timeout) == "function" then filter, timeout = timeout, nil end
  check(1, timeout, "number", "nil")
  check(2, filter, "function", "nil")
  local now = uptime()
  local deadline = now + (timeout or math.huge)
  local remaining, queued = signalLimit
  repeat
    -- At the deadline, drain the existing FIFO without allowing listeners to
    -- keep extending it. An empty FIFO can still have pending bus notifications.
    if now >= deadline then
      local count = computer._state().count
      if count > 0 then
        if queued == 0 then return end
        queued = (queued or count) - 1
      elseif now > deadline then return end
    end
    local signal = table.pack(computer.pullSignal(math.max(0, deadline - now)))
    if signal.n == 0 then return end
    if not filter or filter(table.unpack(signal, 1, signal.n)) then
      return table.unpack(signal, 1, signal.n)
    end
    local after = uptime()
    if deadline < math.huge then
      -- Bound a finite pull even when a stream of callbacks keeps time frozen.
      if now < deadline and after > now then
        if after > deadline then return end
        remaining = signalLimit
      else
        remaining = remaining - 1
      end
    end
    now = after
  until remaining == 0
end

local function filter(name, ...)
  local args = table.pack(...)
  if not name and args.n == 0 then return nil end
  return function(signal, ...)
    if name and not signal:match(name) then return false end
    for i = 1, args.n do
      if args[i] ~= nil and args[i] ~= select(i, ...) then return false end
    end
    return true
  end
end

function event.pull(...)
  local timeout, name = ...
  if type(timeout) == "string" then return event.pullFiltered(filter(...)) end
  check(1, timeout, "number", "nil")
  check(2, name, "string", "nil")
  return event.pullFiltered(timeout, filter(select(2, ...)))
end

function event.pullMultiple(...)
  local patterns = table.pack(...)
  local timeout, first = nil, 1
  if type(patterns[1]) == "number" then timeout, first = patterns[1], 2 end
  if first > patterns.n then return event.pullFiltered(timeout) end
  for i = first, patterns.n do check(i, patterns[i], "string", "nil") end
  return event.pullFiltered(timeout, function(name)
    for i = first, patterns.n do
      if patterns[i] and name:match(patterns[i]) then return true end
    end
    return false
  end)
end

return event
