-- SPDX-License-Identifier: MIT
-- OC1 uses LWJGL 2 scan codes. The OpenOS II keyboard reports Linux codes
-- and its serial console reports byte sequences instead of key releases.
local keyboard = {}
local keys = {
  escape = 1, minus = 12, equals = 13, back = 14, tab = 15,
  lbracket = 26, rbracket = 27, enter = 28, lcontrol = 29,
  semicolon = 39, apostrophe = 40, grave = 41, lshift = 42, backslash = 43,
  comma = 51, period = 52, slash = 53, rshift = 54, numpadmul = 55,
  lmenu = 56, space = 57, capital = 58, numlock = 69, scroll = 70,
  numpad7 = 71, numpad8 = 72, numpad9 = 73, numpadsub = 74,
  numpad4 = 75, numpad5 = 76, numpad6 = 77, numpadadd = 78,
  numpad1 = 79, numpad2 = 80, numpad3 = 81, numpad0 = 82, numpaddecimal = 83,
  f11 = 87, f12 = 88, f19 = 113, kana = 112, convert = 121, noconvert = 123,
  yen = 125, numpadequals = 141, circumflex = 144, at = 145, colon = 146,
  underline = 147, kanji = 148, stop = 149, ax = 150,
  numpadenter = 156, rcontrol = 157, numpadcomma = 179, numpaddiv = 181,
  rmenu = 184, pause = 197, home = 199, up = 200, pageUp = 201, left = 203,
  right = 205, ["end"] = 207, down = 208, pageDown = 209, insert = 210, delete = 211
}
local function row(first, names)
  for i = 1, #names do keys[names:sub(i,i)] = first + i - 1 end
end
row(2, "1234567890")
row(16, "qwertyuiop")
row(30, "asdfghjkl")
row(44, "zxcvbnm")
for i = 1, 10 do keys["f" .. i] = 58 + i end
for i = 13, 18 do keys["f" .. i] = 87 + i end
local reverse = {}
for name, code in pairs(keys) do reverse[code] = name end
keyboard.keys = setmetatable(keys, {__index = reverse})

local nativeKeys = {
  [96] = 156, [97] = 157, [98] = 181, [100] = 184, [102] = 199, [103] = 200,
  [104] = 201, [105] = 203, [106] = 205, [107] = 207, [108] = 208, [109] = 209,
  [110] = 210, [111] = 211, [117] = 141, [119] = 197,
}
for i = 13, 19 do nativeKeys[170 + i] = keys["f" .. i] end

-- Native OpenOS II caches modules across jobs. A pipeline stage must not
-- inherit held keys, half a UTF-8 character or another program's modifiers.
local function state()
  local process = require("oc1.computer")._state()
  if not process.keyboard then
    process.keyboard = {pressedChars={}, pressedCodes={}, charsByCode={}, partial=""}
  end
  return process.keyboard
end
setmetatable(keyboard, {__index = function(_, key)
  if key == "pressedChars" or key == "pressedCodes" then return state()[key] end
end})

function keyboard.isControl(char)
  return type(char) == "number" and (char < 32 or (char >= 127 and char <= 159))
end

function keyboard.isKeyDown(key)
  if type(key) == "string" then return not not keyboard.pressedChars[utf8.codepoint(key)] end
  return not not keyboard.pressedCodes[key]
end

function keyboard.isShiftDown()
  return state().shift or keyboard.isKeyDown(keys.lshift) or keyboard.isKeyDown(keys.rshift)
end

function keyboard.isControlDown()
  return state().control or keyboard.isKeyDown(keys.lcontrol) or keyboard.isKeyDown(keys.rcontrol)
end

function keyboard.isAltDown()
  return state().alt or keyboard.isKeyDown(keys.lmenu) or keyboard.isKeyDown(keys.rmenu)
end

-- Maintain state when signals reach the script, not when they are queued.
function keyboard._signal(name, address, char, code, mods)
  if name ~= "key_down" and name ~= "key_up" then return end
  local owner = state()
  local pressed = name == "key_down" or nil
  if type(code) == "number" and code > 0 then
    local old = owner.charsByCode[code]
    if old then owner.pressedChars[old] = nil end
    owner.charsByCode[code] = pressed and char
    owner.pressedCodes[code] = pressed
  end
  if type(char) == "number" and char > 0 then owner.pressedChars[char] = pressed end
  if mods then
    owner.shift, owner.control, owner.alt = pressed and mods[1], pressed and mods[2], pressed and mods[3]
  end
end

local function address(kind)
  local component = require("component")
  local proxy = component[kind]
  return proxy and proxy.address or kind
end

function keyboard._fromNative(name, source, char, code, player)
  local translated = nativeKeys[code] or (code and code < 89 and code) or 0
  return name, address("keyboard"), math.max(char or 0, 0), translated, player or ""
end

local named = {backspace="back", pageup="pageUp", pagedown="pageDown"}
local controlChars = {enter=13, back=8, tab=9, escape=27, delete=127}
local punct = {
  [" "]="space", ["-"]="minus", ["="]="equals", ["["]="lbracket", ["]"]="rbracket",
  [";"]="semicolon", ["'"]="apostrophe", [string.char(96)]="grave", ["\\"]="backslash",
  [","]="comma", ["."]="period", ["/"]="slash",
}
local shifted = {}
local plain, shiftedChars = "1234567890-=[];'\\,./" .. string.char(96), "!@#$%^&*()_+{}:\"|<>?~"
for i = 1, #plain do shifted[shiftedChars:sub(i,i)] = plain:sub(i,i) end

local function decode(key)
  local s, a, c
  if key:sub(1,6) == "shift-" then key, s = key:sub(7), true end
  if key:sub(1,4) == "alt-" then key, a = key:sub(5), true end
  if key:sub(1,5) == "ctrl-" then key, c = key:sub(6), true end
  key = named[key] or key
  local char = controlChars[key] or 0
  if utf8.len(key) == 1 then
    char = utf8.codepoint(key)
    if char >= 1 and char <= 26 then
      key, c = string.char(char + 96), true
    elseif shifted[key] or key:find("%u") then
      key, s = shifted[key] or key:lower(), true
    end
    key = punct[key] or key
  end
  return char, keys[key] or 0, {s, c, a}
end

local console
local function terminal()
  if console == nil then
    local ok, term = pcall(require, "term")
    console = ok and type(term.key) == "function" and term or false
  end
  return console
end

-- Nonblocking polling. OpenOS II term.key returns UTF-8 bytes separately.
-- Assemble one full character before issuing its key_down / key_up pair.
function keyboard._poll(timeoutMillis)
  local tty = terminal()
  if not tty then return false end
  if tty.isTerminal and io.input and not tty.isTerminal(io.input()) then return false end
  local owner = state()
  if not owner.active then
    tty.write("\27[?1002h\27[?1006h\27[?2004h")
    owner.active = true
  end
  local key, data
  if owner.nextKey then
    key, data = owner.nextKey, owner.nextData
    owner.nextKey, owner.nextData = nil, nil
  else
    key, data = tty.key(math.max(timeoutMillis or 0, 0) / 1000)
  end
  if not key then return false end
  if owner.partial ~= "" and (#key ~= 1 or key:byte() & 0xc0 ~= 0x80) then
    -- A truncated multibyte character must not swallow a following key.
    owner.nextKey, owner.nextData = key, data
    owner.partial, owner.partialAlt, key = "", nil, "?"
  end
  if #key == 5 and key:sub(1,4) == "alt-" and key:byte(5) >= 128 then
    key, owner.partialAlt = key:sub(5), true
  end
  if #key == 1 and key:byte() >= 128 then
    owner.partial = owner.partial .. key
    local first = owner.partial:byte()
    local need = first < 194 and 1 or first < 224 and 2 or first < 240 and 3 or 4
    -- term.key may have the rest in its private read buffer. Drain up to
    -- three continuations immediately, without waiting another event tick.
    while #owner.partial < need do
      local nextKey, nextData = tty.key(0)
      if not nextKey then return false end
      if #nextKey ~= 1 or nextKey:byte() & 0xc0 ~= 0x80 then
        owner.nextKey, owner.nextData = nextKey, nextData
        break
      end
      owner.partial = owner.partial .. nextKey
    end
    key = utf8.len(owner.partial) and owner.partial or "?"
    if owner.partialAlt then key = "alt-" .. key end
    owner.partial, owner.partialAlt = "", nil
  end
  if key == "unknown" then return false end
  local push = require("oc1.computer").pushSignal
  if key == "mouse" then
    local button = data.button
    local id = address("screen")
    if button & 64 ~= 0 then
      return push("scroll", id, data.x, data.y, button & 1 == 0 and 1 or -1, "")
    end
    local action = not data.pressed and "drop" or button & 32 ~= 0 and "drag" or "touch"
    local index = button & 3
    return push(action, id, data.x, data.y, index == 2 and 1 or index == 1 and 2 or 0, "")
  end
  local id = address("keyboard")
  if key == "paste" then return push("clipboard", id, data, "") end
  return require("oc1.computer")._serialKey(id, decode(key))
end

function keyboard._restore()
  local process = require("oc1.computer")._state()
  if process.keyboard and process.keyboard.active then console.write("\27[?1002l\27[?1006l\27[?2004l") end
  process.keyboard = nil
end

return keyboard
