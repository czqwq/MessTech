-- SPDX-License-Identifier: MIT
-- OC1 machine API backed by OpenOS II and the OC2 device bus.
local kernel = rawget(_G, "computer")
local try = require("oc1.try")
local MAX_SIGNALS = 1024
local computer = {_signalLimit = MAX_SIGNALS}
local devices, systemId, address, bridgeId, soundId, observedGeneration
local bridgeChecked = false
local contexts = setmetatable({}, {__mode = "k"})

-- OpenOS II shares package.loaded between foreground jobs and background threads.
-- Match the process key used by its devices library so one script cannot drain
-- another script's pending signals or install callbacks in its environment.
local function owner()
  local system = package.loaded.system
  local streams = system and system.streams and system.streams()
  return streams and (streams.process or streams) or computer
end

function computer._state(key)
  key = key or owner()
  local state = contexts[key]
  if not state then
    state = {queue = {}, first = 1, count = 0, levels = {}, nextProbe = 0}
    contexts[key] = state
  end
  return state
end

function computer._restore()
  local key = owner()
  local state = contexts[key]
  if state and state.processes then
    for process in pairs(state.processes) do process._restore() end
  end
  if state and state.children then
    while next(state.children) do
      local child = next(state.children)
      child.thread:kill()
    end
  end
  contexts[key] = nil
end

local function bus()
  devices = devices or require("devices")
  return devices
end

function computer._attach(shared, list, host)
  devices, address = shared, host
  bridgeChecked = true
  observedGeneration = observedGeneration or shared.generation
  systemId, bridgeId, soundId = nil, nil, nil
  for _, device in ipairs(list) do
    for _, name in ipairs(device.typeNames or {}) do
      if name == "system" or name == "syscon" then
        systemId = device.deviceId
      elseif name == "opencomputers" then
        bridgeId = device.deviceId
      elseif name == "sound_card" and not soundId then
        soundId = device.deviceId
      end
    end
  end
end

-- Programs can wait for an OC signal without ever importing component.
-- Locate the bridge without loading the complete peripheral and GPU layers.
local function findBridge(shared)
  local device = shared.find and shared:find("opencomputers")
  bridgeId, bridgeChecked = device and device.deviceId, true
  observedGeneration = observedGeneration or shared.generation
end

local function system(method)
  if not systemId then
    local device = assert(bus():find("system"))
    systemId = device.deviceId
  end
  return bus():invoke(systemId, method)
end

function computer.address()
  if not address then
    local ok, value = try(system, "address")
    address = ok and value or systemId
  end
  return address
end

function computer.energy() return system("energy") end
function computer.maxEnergy() return system("maxEnergy") end
function computer.isRobot() return system("isRobot") end
function computer.isRunning() return system("isRunning") end

function computer.uptime()
  if kernel then return kernel.uptime() end
  return require("oc2.clock").ms() / 1000
end

function computer.realTime()
  local time = require("posix.time")
  if time.CLOCK_REALTIME then
    local now = time.clock_gettime(time.CLOCK_REALTIME)
    if now then return now.tv_sec + now.tv_nsec / 1e9 end
  end
  return os.time()
end

function computer.totalMemory()
  if kernel then return kernel.totalMemory() end
  return system("totalMemory")
end

function computer.freeMemory()
  if kernel then return kernel.freeMemory() end
  local f = io.open("/proc/meminfo", "r")
  if not f then return 0 end
  local available = f:read("a"):match("MemAvailable:%s*(%d+)")
  f:close()
  return (tonumber(available) or 0) * 1024
end

function computer.getBootAddress()
  local drive = require("oc1.filesystem").get("/")
  return drive and drive.address
end

function computer.tmpAddress()
  local drive, mount = require("oc1.filesystem").get("/tmp")
  if drive and mount == "/tmp" then return drive.address end
end

function computer.getArchitectures() return {_VERSION} end
function computer.getArchitecture() return _VERSION end
function computer.setArchitecture(name)
  if name == _VERSION then return false end
  return nil, "the guest Lua interpreter is part of the installed operating system"
end

function computer.setBootAddress()
  return nil, "boot order is determined by the firmware and drive slots"
end

-- OpenOS II is a single-user guest. Do not simulate changing server permissions.
function computer.users() end
function computer.addUser() return nil, "guest user management is unavailable" end
computer.removeUser = computer.addUser

function computer.shutdown(reboot)
  if not kernel then return nil, "power control requires OpenOS II" end
  if reboot then return kernel.reboot() end
  return kernel.shutdown()
end

local classes = {
  computer = "system", screen = "display", gpu = "display", keyboard = "input",
  filesystem = "volume", modem = "network", sound_card = "multimedia"
}

function computer.getDeviceInfo()
  local info = {}
  for id, kind in require("component").list() do
    info[id] = {class = classes[kind] or "generic", description = kind}
  end
  -- Fetch the optional OC metadata in one request, and only for this API.
  -- Keep the local descriptions for missing, filtered or disconnected nodes.
  if bridgeId then
    local ok, native = try(require("oc1.bridge").deviceInfo, devices, bridgeId)
    if ok and type(native) == "table" then
      for id, attributes in pairs(native) do
        if info[id] and type(attributes) == "table" then
          for name, value in pairs(attributes) do info[id][name] = value end
        end
      end
    end
  end
  return info
end

-- OC1's optional installation disks do not ship with the guest.
function computer.getProgramLocations() return {} end

local function tone(hz, seconds)
  if not soundId then
    local card = bus():find("sound_card")
    soundId = card and card.deviceId
  end
  if not soundId or not bus():invoke(soundId, "beep", hz, math.floor(seconds * 1000)) then
    local term = package.loaded.term
    local out = term and term.stream or io.stdout
    out:write("\7")
    if out.flush then out:flush() end
  end
  computer._sleep(seconds)
end

function computer.beep(frequency, duration)
  if type(frequency) == "string" and duration == nil then
    for mark in frequency:gmatch("[%.%-]") do
      tone(440, mark == "." and 0.1 or 0.3)
    end
    return
  end
  frequency = math.floor(frequency or 440)
  if frequency < 20 or frequency > 2000 then error("invalid frequency", 2) end
  tone(frequency, math.min(5, math.max(0.05, duration or 0.1)))
end

local function enqueue(state, signal)
  if state.count == MAX_SIGNALS then return false end
  local tail = (state.first + state.count - 1) % MAX_SIGNALS + 1
  state.queue[tail] = signal
  state.count = state.count + 1
  if state.thread and not state.paused then state.thread.native.deadline = 0 end
  return true
end

-- OpenOS II already fans out kernel and device notifications. OC1 software
-- signals and the payload of an OC modem RPC instead enter just one thread.
local function distribute(state, sender, signal, release)
  if state ~= sender and not state.paused and (not release or state.count <= MAX_SIGNALS - 2) then
    enqueue(state, signal)
    if release then enqueue(state, release) end
  end
  if state.children then
    for child in pairs(state.children) do distribute(child, sender, signal, release) end
  end
end

local function broadcast(sender, signal, release)
  local root = sender
  while root.parent do root = root.parent end
  if root.children then distribute(root, sender, signal, release) end
end

function computer._push(state, ...)
  local signal = table.pack(...)
  if not enqueue(state, signal) then return false end
  broadcast(state, signal)
  return true
end

function computer.pushSignal(name, ...)
  if type(name) ~= "string" then error("signal name must be a string", 2) end
  return computer._push(computer._state(), name, ...)
end

-- A serial key has no physical key-up event. Reserve both slots together
-- so a busy thread cannot see a permanently held key. Keep inferred modifiers
-- on the queued event, private from the OC1 arguments delivered to scripts.
function computer._serialKey(address, char, code, modifiers)
  local state = computer._state()
  if state.count > MAX_SIGNALS - 2 then return false end
  local down = table.pack("key_down", address, char, code, "")
  local up = table.pack("key_up", address, char, code, "")
  down.modifiers, up.modifiers = modifiers, modifiers
  enqueue(state, down)
  enqueue(state, up)
  broadcast(state, down, up)
  return true
end

local function dequeue(state)
  if state.count == 0 then return end
  local signal = state.queue[state.first]
  state.queue[state.first] = nil
  state.first = state.first % MAX_SIGNALS + 1
  state.count = state.count - 1
  return signal
end

local function fetchSignal(id)
  return table.pack(require("oc1.bridge").pullSignal(devices, id))
end

local function nativeOC(state, id)
  -- "signal" carries a notification only. Fetch exactly one full message
  -- through the blob-aware RPC path, preserving binary strings and nil slots.
  state.nextProbe = computer.uptime() + 1
  local ok, values = try(fetchSignal, id)
  if ok and type(values[1]) == "string" then
    broadcast(state, values)
    return values
  end
end

local function changed(state)
  local component = package.loaded.component
  if component and component._changes then
    local added, removed = component._changes()
    for addr, name in pairs(removed) do
      state.levels[addr] = nil
      computer.pushSignal("component_removed", addr, name)
    end
    for addr, name in pairs(added) do computer.pushSignal("component_added", addr, name) end
  else
    findBridge(devices)
  end
  observedGeneration = devices.generation
  return dequeue(state)
end

local sides = {down = 0, up = 1, back = 2, front = 3, left = 4, right = 5}
local fetched = setmetatable({}, {__mode = "k"})
local function fromBus(state, event)
  local kind, id, data = event.type, event.deviceId, event.data
  if kind == "signal" and id and id == bridgeId then
    -- devices.lua queues the same notification object for each listener.
    -- The bridge has a single FIFO. A second fetch would steal the next item.
    if fetched[event] then return end
    fetched[event] = true
    return nativeOC(state, id)
  elseif kind == "redstoneChanged" and id and type(data) == "table" and data.side ~= nil then
    local side = sides[data.side] or data.side
    local levels = state.levels[id] or {}
    local old = data.oldValue or levels[side] or 0
    levels[side] = data.value
    state.levels[id] = levels
    return table.pack("redstone_changed", id, side, old, data.value)
  elseif kind == "devicesChanged" or kind == "eventsDropped" then
    if kind == "eventsDropped" then state.nextProbe = 0 end
    return changed(state)
  elseif kind then
    return table.pack(kind, id, data)
  end
end

-- Kernel notifications wake us to poll the corresponding interface. They
-- are not OC1 signals and must not escape from an unfiltered event.pull().
local wake = {port = true, serial = true, bus = true, sound = true}
local function wait(state, seconds, keyboard)
  if not kernel then
    local message = devices:waitEvent(math.ceil(seconds * 1000))
    if message then return fromBus(state, message) end
    return
  end
  local signal = table.pack(kernel.pullSignal(seconds))
  local name = signal[1]
  if not name or wake[name] then return end
  if name == "key_down" or name == "key_up" then
    return table.pack(keyboard._fromNative(table.unpack(signal, 1, signal.n)))
  end
  return signal
end

function computer._checkpoint(state)
  while state.paused do kernel.pullSignal() end
end

-- Context.pause postpones the next component call. Sleeping via OC1 event.pull
-- here would dispatch callbacks recursively and consume the caller's signals.
function computer._waitForCall(ticks)
  if not kernel then
    local request = {tv_sec=ticks // 20, tv_nsec=ticks % 20 * 50000000}
    return assert(require("posix.time").nanosleep(request))
  end
  local state = computer._state()
  local deadline = computer.uptime() + ticks / 20
  local keyboard = require("oc1.keyboard")
  repeat
    computer._checkpoint(state)
    local signal = wait(state, math.max(0, deadline - computer.uptime()), keyboard)
    if signal then enqueue(state, signal) end
  until computer.uptime() >= deadline
  computer._checkpoint(state)
end

function computer._waitForDatabase(database)
  if bridgeId then require("oc1.bridge").waitForDatabase(devices, bridgeId, database) end
end

-- A zero-time kernel pull lets the native scheduler start/wake children.
-- Preserve a simultaneous real input instead of losing it to the scheduler.
function computer._pump(state)
  if not state.thread and kernel then
    local signal = wait(state, 0, require("oc1.keyboard"))
    if signal then enqueue(state, signal) end
  end
end

function computer._rawPull(timeout)
  local state = computer._state()
  computer._checkpoint(state)
  local deadline = computer.uptime() + (timeout or math.huge)
  if state.count > 0 and state.children and next(state.children) then computer._pump(state) end
  local signal = dequeue(state)
  if not signal then
    local keyboard = require("oc1.keyboard")
    local shared = bus()
    if not bridgeChecked then findBridge(shared) end
    repeat
      computer._checkpoint(state)
      if not state.parent then keyboard._poll(0) end
      signal = dequeue(state)
      if signal then break end
      local event = shared:waitEvent(0)
      if event then
        signal = fromBus(state, event)
      elseif observedGeneration and observedGeneration ~= shared.generation then
        -- OpenOS II can consume devicesChanged while refreshing a device list.
        signal = changed(state)
      elseif bridgeId and state.nextProbe <= computer.uptime() and deadline > computer.uptime() then
        -- Recover messages queued before subscribing, or after a lost wakeup.
        signal = nativeOC(state, bridgeId)
      end
      if signal then break end
      signal = wait(state, math.max(0, math.min(0.1, deadline - computer.uptime())), keyboard)
      computer._checkpoint(state)
      signal = signal or dequeue(state)
    until signal or computer.uptime() >= deadline
  end
  if signal then
    if signal[1] == "component_added" or signal[1] == "component_removed" then
      local component = package.loaded.component
      if not signal.handled and component and component._hotplug then
        signal.handled = true
        component._hotplug(signal[1], signal[2], signal[3])
      end
    elseif signal[1] == "key_down" or signal[1] == "key_up" then
      local keyboard = require("oc1.keyboard")
      keyboard._signal(signal[1], signal[2], signal[3], signal[4], signal.modifiers)
      if signal[1] == "key_down" and signal[4] == keyboard.keys.c and keyboard.isControlDown() then
        local now = computer.uptime()
        if now - (state.lastInterrupt or -math.huge) > 1 then
          state.lastInterrupt = now
          enqueue(state, table.pack("interrupted", now))
        end
      end
    end
    return table.unpack(signal, 1, signal.n)
  end
end

function computer.pullSignal(timeout)
  return require("oc1.event")._dispatch(timeout)
end

function computer._sleep(seconds)
  local deadline = computer.uptime() + seconds
  repeat computer.pullSignal(math.max(0, deadline - computer.uptime())) until computer.uptime() >= deadline
end

return computer
