-- SPDX-License-Identifier: MIT
-- Line input for term.read. Text positions are in codepoints; clipping and
-- cursor placement are in screen columns. No password is sent unmasked.
local unicode = require("oc1.unicode")
local keyboard = require("oc1.keyboard")
local text = require("oc1.text")
local keys = keyboard.keys

return function(term, history, dobreak, hint, pwchar, filter)
  history = history or {}
  hint = hint or history.hint
  pwchar = pwchar or history.pwchar
  filter = filter or history.filter
  if dobreak == nil then dobreak = history.dobreak end
  local window = term.window
  local x, y = term.getCursor()
  local width = term.getViewport()
  if x > width then
    term.write("\n")
    x, y = term.getCursor()
  end
  local room = width - x + 1
  local line, index, left, shown = "", 0, 0, 0
  local historyIndex, draft = 0, ""
  local hints, choice
  local function mask(s)
    if type(pwchar) == "string" then return pwchar:rep(unicode.len(s)) end
    if type(pwchar) == "function" then return pwchar(s) end
    return s
  end
  local function draw()
    left = math.max(0, math.min(index, left))
    local prefix = mask(unicode.sub(line, left + 1, index))
    if unicode.wlen(prefix) >= room then
      local fit = unicode.wtrunc(unicode.reverse(prefix), room)
      left = math.max(0, index - unicode.len(fit))
      prefix = mask(unicode.sub(line, left + 1, index))
    end
    local visible = unicode.wtrunc(mask(unicode.sub(line, left + 1)), room + 1)
    local columns = unicode.wlen(visible)
    local clear = (" "):rep(math.max(0, shown - columns))
    if visible ~= "" or #clear > 0 then
      window.gpu.set(window.dx + x, window.dy + y, visible .. clear)
    end
    shown = columns
    term.setCursor(math.min(width, x + unicode.wlen(prefix)), y)
  end

  local function insert(s)
    line = unicode.sub(line, 1, index) .. s .. unicode.sub(line, index + 1)
    index = index + unicode.len(s)
  end

  local function accept()
    if type(filter) == "string" then return line:match(filter) ~= nil end
    if type(filter) == "function" then return filter(line) end
    return true
  end

  local function save()
    index = unicode.len(line)
    draw()
    if dobreak ~= false then term.write("\n") end
    local entry = text.trim(line)
    if not pwchar and entry ~= "" and entry ~= history[1] then
      table.insert(history, 1, entry)
      local limit = math.max(0, math.floor(tonumber(require("oc1.os").getenv("HISTSIZE")) or 10))
      history[limit + 1] = nil
    end
    return line .. "\n"
  end

  local function paste(data)
    local first, rest = data:gsub("\r\n?", "\n"):match("^([^\n]*)\n?(.*)$")
    insert(first:gsub("[%c]", " "))
    if data:find("[\r\n]") then
      window.paste = rest ~= "" and rest or nil
      return accept()
    end
    return false
  end

  while true do
    local name, address, char, code
    if window.paste then
      name, address, char = "clipboard", term.keyboard(), window.paste
      window.paste = nil
    else
      name, address, char, code = term.pull()
    end
    if name == "interrupted" then
      term.write("^C\n")
      return false, name
    elseif name == "clipboard" and address == term.keyboard() then
      hints = nil
      if paste(char) then return save() end
      draw()
    elseif (name == "touch" or name == "drag") and address == term.screen() and code == window.dy+y then
      hints = nil
      local col = math.max(0, char - window.dx - x)
      local fit = unicode.wtrunc(mask(unicode.sub(line, left+1)), col+1)
      index = math.min(unicode.len(line), left + unicode.len(fit))
      draw()
    elseif name == "key_down" and address == term.keyboard() then
      local length = unicode.len(line)
      local ctrl = keyboard.isControlDown()
      if code ~= keys.tab and code ~= keys.lshift and code ~= keys.rshift then hints = nil end
      if code == keys.enter or code == keys.numpadenter then
        if accept() then return save() end
        require("oc1.display").send("\7")
      elseif ctrl and code == keys.d then
        return nil
      elseif code == keys.tab and hint then
        if not hints then
          hints = type(hint) == "function" and hint(line, index+1) or hint
          choice = 0
        end
        if type(hints) == "table" and #hints > 0 then
          if keyboard.isShiftDown() then
            choice = choice > 1 and choice - 1 or #hints
          else
            choice = choice % #hints + 1
          end
          line = hints[choice]
          index = math.max(0, unicode.len(line) - (length - index))
        end
      elseif code == keys.up or code == keys.down then
        if historyIndex == 0 then draft = line end
        historyIndex = math.max(0, math.min(#history, historyIndex + (code == keys.up and 1 or -1)))
        line = historyIndex == 0 and draft or history[historyIndex]
        index, left = unicode.len(line), 0
      elseif code == keys.home or ctrl and code == keys.a then
        index = 0
      elseif code == keys["end"] or ctrl and code == keys.e then
        index = length
      elseif code == keys.back or code == keys.left or ctrl and code == keys.w then
        local start = math.max(0, index - 1)
        if ctrl then
          local prefix = unicode.sub(line, 1, index)
          start = unicode.len((prefix:gsub("%S+%s*$", "")))
          if start == index then start = 0 end
        end
        if code ~= keys.left then
          line = unicode.sub(line, 1, start) .. unicode.sub(line, index+1)
        end
        index = start
      elseif code == keys.right then
        if ctrl then
          index = index + unicode.len(unicode.sub(line, index+1):match("^%s*%S*"))
        else
          index = math.min(index+1, length)
        end
      elseif code == keys.delete then
        line = unicode.sub(line, 1, index) .. unicode.sub(line, index+2)
      elseif ctrl and code == keys.k then
        line = unicode.sub(line, 1, index)
      elseif ctrl and code == keys.u then
        line, index = unicode.sub(line, index+1), 0
      elseif char and char >= 32 and not keyboard.isControl(char) then
        insert(unicode.char(char))
      end
      draw()
    end
  end
end
