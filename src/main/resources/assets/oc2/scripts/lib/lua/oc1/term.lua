-- SPDX-License-Identifier: MIT
-- OC1 term and tty use the GPU for output. Keep window state per OpenOS II
-- process while still sharing the display hardware between processes.
local unicode = require("oc1.unicode")
local component = require("component")
local computer = require("oc1.computer")
local display = require("oc1.display")
local try = require("oc1.try")
local term = {internal={}, stream={handle="tty"}}

local function initialCursor()
  -- A DSR request would be consumed by OpenOS II's ANSI key decoder as F3.
  local devices = require("devices")
  local system = devices:find("system")
  local pos = devices:invoke(system.deviceId, "getCursor")
  return assert(tonumber(pos[1])), assert(tonumber(pos[2]))
end

local function create(gpu, dx, dy, width, height)
  local w = {
    x=1, y=1, dx=dx or 0, dy=dy or 0, width=width, height=height, fullscreen=not width,
    gpu=gpu, blink=true, pending="", scrolled=0
  }
  w.serial = gpu.address == require("oc1.address")(computer.address(), "gpu")
  if w.fullscreen then w.width, w.height = gpu.getViewport() end
  if w.serial and w.fullscreen then
    local ok, x, y = try(initialCursor)
    if ok then w.x, w.y = math.min(x, w.width), math.min(y, w.height) end
  end
  return w
end

local function window()
  local state = computer._state()
  if not state.terminal then state.terminal = create(component.gpu) end
  local w = state.terminal
  if w.fullscreen then w.width, w.height = w.gpu.getViewport() end
  return w
end

setmetatable(term, {__index = function(_, key)
  if key == "window" then return window() end
end})

local function cursor(w)
  if w.serial then
    local y = math.max(1, math.min(w.height, w.y)) + w.dy
    local x = math.max(1, math.min(w.width, w.x)) + w.dx
    display.send(string.format("\27[%d;%dH", y, x))
  end
end

function term.internal.open(dx, dy, width, height)
  return create(term.gpu(), dx, dy, width, height)
end

function term.internal.run_in_window(target, fn, ...)
  local state = computer._state()
  local previous = state.terminal
  local restore <close> = setmetatable({}, {__close=function() state.terminal = previous end})
  if target then state.terminal = target end
  return fn(...)
end

function term.bind(gpu, target)
  local w = target or window()
  w.gpu, w.keyboard = gpu, nil
  w.serial = gpu.address == require("oc1.address")(computer.address(), "gpu")
  if w.fullscreen then w.width, w.height = gpu.getViewport() end
end

function term.gpu() return window().gpu end
function term.screen() return term.gpu().getScreen() end

function term.keyboard()
  local w = window()
  if not w.keyboard then
    local screen = component.proxy(w.gpu.getScreen())
    local keyboards = screen and screen.getKeyboards()
    w.keyboard = keyboards and keyboards[1] or component.keyboard.address
  end
  return w.keyboard
end

function term.isAvailable()
  local state = computer._state()
  local gpu = state.terminal and state.terminal.gpu or component.gpu
  return not not (gpu and gpu.getScreen())
end

function term.getViewport()
  local w = window()
  return w.width, w.height, w.dx, w.dy, w.x, w.y
end

function term.setViewport(width, height, dx, dy, x, y)
  local w = window()
  width, height = math.floor(width), math.floor(height)
  assert(width > 0 and height > 0, "positive viewport dimensions expected")
  w.fullscreen = false
  w.width, w.height, w.dx, w.dy = width, height, dx or 0, dy or 0
  w.x, w.y = x or 1, y or 1
  cursor(w)
end

function term.getGlobalArea()
  local w = window()
  return w.dx + 1, w.dy + 1, w.width, w.height
end

function term.getCursor()
  local w = window()
  return w.x, w.y
end

function term.setCursor(x, y)
  local w = window()
  w.x, w.y = math.floor(x), math.floor(y)
  cursor(w)
end

function term.getCursorBlink() return window().blink end

function term.setCursorBlink(enabled)
  local w = window()
  w.blink = not not enabled
  if w.serial then display.send(w.blink and "\27[?25h" or "\27[?25l") end
end

local function scroll(w, lines)
  if not lines then
    if w.y < 1 then lines = w.y - 1
    elseif w.y > w.height then lines = w.y - w.height
    else return 0 end
  end
  lines = math.max(-w.height, math.min(w.height, math.floor(lines)))
  if lines == 0 then return 0 end
  local count = math.abs(lines)
  if not (w.serial and w.fullscreen and display.scroll(lines)) then
    local keep = w.height - count
    if keep > 0 then
      w.gpu.copy(w.dx + 1, w.dy + 1 + math.max(lines, 0), w.width, keep, 0, -lines)
    end
    w.gpu.fill(w.dx + 1, w.dy + 1 + (lines > 0 and keep or 0), w.width, count, " ")
  end
  w.y = math.max(1, math.min(w.height, w.y))
  w.scrolled = w.scrolled + lines
  return lines
end

function term.scroll(lines)
  local w = window()
  local n = scroll(w, lines)
  cursor(w)
  return n
end
term.stream.scroll = term.scroll

function term.clear()
  local w = window()
  w.gpu.fill(1 + w.dx, 1 + w.dy, w.width, w.height, " ")
  w.x, w.y = 1, 1
  cursor(w)
end

function term.clearLine()
  local w = window()
  w.gpu.fill(1 + w.dx, w.y + w.dy, w.width, 1, " ")
  w.x = 1
  cursor(w)
end

local ansi = {
  [0]=0,0xff0000,0x00ff00,0xffff00,0x0000ff,0xff00ff,0x00b6ff,0xffffff,
  0x7f7f7f,0xff5555,0x55ff55,0xffff55,0x5555ff,0xff55ff,0x55ffff,0xffffff
}

local function colors(gpu, args)
  local i = 1
  while i <= #args do
    local n = args[i]
    if n == 0 then
      gpu.setBackground(0)
      gpu.setForeground(0xffffff)
    elseif n == 7 or n == 27 then
      local fg, fp = gpu.getForeground()
      gpu.setForeground(gpu.getBackground())
      gpu.setBackground(fg, fp)
    elseif n >= 30 and n <= 37 then gpu.setForeground(ansi[n - 30])
    elseif n >= 40 and n <= 47 then gpu.setBackground(ansi[n - 40])
    elseif n >= 90 and n <= 97 then gpu.setForeground(ansi[n - 82])
    elseif n >= 100 and n <= 107 then gpu.setBackground(ansi[n - 92])
    elseif n == 39 then gpu.setForeground(0xffffff)
    elseif n == 49 then gpu.setBackground(0)
    elseif n == 38 or n == 48 then
      local set = n == 38 and gpu.setForeground or gpu.setBackground
      if args[i+1] == 2 and args[i+4] then
        set(((args[i+2] & 255) << 16) | ((args[i+3] & 255) << 8) | (args[i+4] & 255))
        i = i + 4
      elseif args[i+1] == 5 and args[i+2] then
        local c = args[i+2] & 255
        if c < 16 then set(ansi[c])
        elseif c >= 232 then set((8 + (c-232)*10) * 0x010101)
        else
          local function v(k) return k == 0 and 0 or 55 + 40*k end
          c = c - 16
          set((v(c//36) << 16) | (v((c//6)%6) << 8) | v(c%6))
        end
        i = i + 2
      end
    end
    i = i + 1
  end
end

local function escape(w, sequence, command)
  local args = {}
  for part in (sequence .. ";"):gmatch("([^;]*);") do args[#args+1] = tonumber(part) or 0 end
  local first = args[1] or 0
  local n = math.max(1, first)
  local gpu = w.gpu
  if command == "A" then w.y = math.max(1, w.y - n)
  elseif command == "B" then w.y = math.min(w.height, w.y + n)
  elseif command == "C" then w.x = math.min(w.width, w.x + n)
  elseif command == "D" then w.x = math.max(1, w.x - n)
  elseif command == "G" then w.x = math.min(w.width, n)
  elseif command == "d" then w.y = math.min(w.height, n)
  elseif command == "H" or command == "f" then
    w.x = math.min(w.width, math.max(1, args[2] or 1))
    w.y = math.min(w.height, n)
  elseif command == "m" then colors(gpu, args)
  elseif command == "K" or command == "J" then
    local x = first == 0 and w.x or 1
    local stop = first == 1 and w.x or w.width
    if stop >= x then gpu.fill(x+w.dx, w.y+w.dy, stop - x + 1, 1, " ") end
    if command == "J" then
      if first ~= 0 and w.y > 1 then gpu.fill(w.dx+1, w.dy+1, w.width, w.y-1, " ") end
      if first ~= 1 and w.y < w.height then gpu.fill(w.dx+1, w.dy+w.y+1, w.width, w.height-w.y, " ") end
    end
  elseif command == "S" then scroll(w, n)
  elseif command == "T" then scroll(w, -n)
  elseif command == "7" or command == "s" then
    w.saved = {w.x, w.y, {gpu.getForeground()}, {gpu.getBackground()}}
  elseif command == "8" or command == "u" then
    local saved = w.saved or {1,1,{0xffffff},{0}}
    w.x, w.y = saved[1], saved[2]
    gpu.setForeground(table.unpack(saved[3]))
    gpu.setBackground(table.unpack(saved[4]))
  elseif (command == "h" or command == "l") and sequence == "?25" then
    term.setCursorBlink(command == "h")
  end
end

local function writeSegment(w, s, wrap)
  while #s > 0 do
    local space = w.width - w.x + 1
    local part = unicode.wtrunc(s, space + 1)
    if part ~= "" then
      w.gpu.set(w.x + w.dx, w.y + w.dy, part)
      w.x = w.x + unicode.wlen(part)
      s = s:sub(#part + 1)
    elseif w.width == 1 and space > 0 then
      w.gpu.set(1 + w.dx, w.y + w.dy, "?")
      s = unicode.sub(s, 2)
      w.x = 2
    end
    if not wrap then return end
    if #s > 0 then
      if w.x == w.width then w.gpu.set(w.x + w.dx, w.y + w.dy, " ") end
      w.x, w.y = 1, w.y + 1
      scroll(w)
    end
  end
end

function term.write(value, wrap)
  local w = window()
  local s, i = w.pending .. tostring(value), 1
  w.pending = ""
  scroll(w)
  while i <= #s do
    local j = s:find("[\7\8\t\r\n\v\12\27]", i) or (#s + 1)
    if j > i then writeSegment(w, s:sub(i,j-1), wrap ~= false and not w.nowrap) end
    if j > #s then break end
    local c = s:sub(j,j)
    i = j + 1
    if c == "\n" then w.x, w.y = 1, w.y + 1
    elseif c == "\r" then w.x = 1
    elseif c == "\v" then w.y = w.y + 1
    elseif c == "\t" then w.x = (w.x - 1) // 8 * 8 + 9
    elseif c == "\8" then w.x = math.max(1, w.x - 1)
    elseif c == "\7" then display.send("\7")
    elseif c == "\12" then term.clear()
    elseif c == "\27" then
      local nextByte = s:sub(i,i)
      local args, command, after
      if nextByte == "[" then
        args, command, after = s:match("^([%d;?]*)([@-~])()", i + 1)
      elseif nextByte ~= "" then
        args, command, after = "", nextByte, i + 1
      end
      if not command then
        if #s - j < 80 and s:sub(i+1):match("^[%d;?]*$") then w.pending = s:sub(j) end
        break
      end
      escape(w, args, command)
      i = after
    end
    scroll(w)
  end
  cursor(w)
end

function term.pull(...)
  return require("oc1.event").pull(...)
end

function term.read(...)
  return require("oc1.lineedit")(term, ...)
end

function term.stream:write(s)
  local w = window()
  local before = w.scrolled
  term.write(s)
  return w.scrolled - before
end

function term.stream.read() return term.read(window().cursor) end
function term.stream.close() return nil, "tty: invalid operation" end
term.stream.seek = term.stream.close

function term._restore()
  local keyboard = package.loaded["oc1.keyboard"]
  if keyboard then keyboard._restore() end
  local state = computer._state()
  if state.terminal then
    if state.terminal.serial then display.send("\27[0m\27[?25h") end
    state.terminal = nil
  end
end

return term
