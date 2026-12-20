-- SPDX-License-Identifier: MIT
-- Read OC1 serialization data without compiling an incoming modem payload as
-- Lua code. Accept the serializer's literals, table keys and special numbers.
local check = require("oc1.check")
local names = {a = "\a", b = "\b", f = "\f", n = "\n", r = "\r", t = "\t", v = "\v",
  ["\\"] = "\\", ['"'] = '"', ["'"] = "'", ["\n"] = "\n"}

local function parse(input)
  local pos, length = 1, #input
  local function invalid()
    error("invalid serialized value at byte " .. pos, 0)
  end
  local function take(pattern)
    local first, last = input:find(pattern, pos)
    if first then
      pos = last + 1
      return input:sub(first, last)
    end
  end
  local function token()
    take("^%s*")
    return input:sub(pos, pos)
  end
  local function quoted(quote)
    local chunks = {}
    pos = pos + 1
    while pos <= length do
      local last = input:find("[\\\r\n" .. quote .. "]", pos)
      if not last then invalid() end
      chunks[#chunks + 1] = input:sub(pos, last - 1)
      pos = last + 1
      local ch = input:sub(last, last)
      if ch == quote then return table.concat(chunks) end
      if ch ~= "\\" then invalid() end
      local esc = input:sub(pos, pos)
      local value = names[esc]
      if value then
        pos = pos + 1
      elseif esc == "z" then
        pos = pos + 1
        take("^%s*")
        value = ""
      elseif esc == "x" then
        pos = pos + 1
        value = string.char(tonumber(take("^%x%x") or invalid(), 16))
      elseif esc == "u" then
        local hex = take("^u{%x+}") or invalid()
        value = utf8.char(tonumber(hex:sub(3, -2), 16))
      elseif esc == "\r" then
        pos = pos + 1
        take("^\n")
        value = "\n"
      else
        local dec = take("^%d%d?%d?") or invalid()
        value = string.char(tonumber(dec))
      end
      chunks[#chunks + 1] = value
    end
    invalid()
  end
  local function read(depth)
    if depth > 80 then invalid() end
    local ch = token()
    if ch == "'" or ch == '"' then return quoted(ch) end
    if ch == "{" then
      pos = pos + 1
      local result, index = {}, 1
      while token() ~= "}" do
        local key
        if input:sub(pos, pos) == "[" then
          pos = pos + 1
          key = read(depth + 1)
          if token() ~= "]" then invalid() end
          pos = pos + 1
          if token() ~= "=" then invalid() end
          pos = pos + 1
        else
          local label = take("^[%a_][%w_]*%s*=")
          if label then
            key = label:match("^[%a_][%w_]*")
          else
            key, index = index, index + 1
          end
        end
        result[key] = read(depth + 1)
        local sep = token()
        if sep == "}" then break end
        if sep ~= "," and sep ~= ";" then invalid() end
        pos = pos + 1
      end
      pos = pos + 1
      return result
    end
    if take("^true") then return true end
    if take("^false") then return false end
    if take("^nil") then return nil end
    if take("^math%.huge") then return math.huge end
    if take("^%-math%.huge") then return -math.huge end
    if take("^0/0") then return 0/0 end
    local number = take("^[%+%-%.%w]+")
    return (number and tonumber(number)) or invalid()
  end
  local value = read(0)
  take("^%s*;?%s*")
  if pos <= length then invalid() end
  return value
end

return function(input)
  check(1, input, "string")
  local ok, value = pcall(parse, input)
  if ok then return value end
  return nil, tostring(value)
end
