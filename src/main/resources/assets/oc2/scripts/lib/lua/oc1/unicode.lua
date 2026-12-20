-- OpenComputers indexes Unicode scalar values, not the bytes of a Lua string.
local unicode = {char = utf8.char}
local replacement = utf8.char(0xfffd)

-- Match OC's string conversion even for partially corrupt UTF-8 input.
local function validated(value)
  local length, bad = utf8.len(value)
  if length then return value, length end
  local parts, pos = {}, 1
  while bad do
    parts[#parts+1] = value:sub(pos, bad - 1)
    parts[#parts+1] = replacement
    pos = bad + 1
    length, bad = utf8.len(value, pos)
  end
  parts[#parts+1] = value:sub(pos)
  value = table.concat(parts)
  return value, utf8.len(value)
end

function unicode.len(value)
  local _, n = validated(value)
  return n
end

function unicode.sub(value, first, last)
  local s, n = validated(value)
  last = last or n
  first = first < 0 and math.max(1, n + first + 1) or math.max(1, first)
  last = last < 0 and n + last + 1 or math.min(n, last)
  if first > last then return "" end
  if n == #s then return s:sub(first, last) end
  return s:sub(utf8.offset(s, first), utf8.offset(s, last + 1) - 1)
end

function unicode.reverse(value)
  local s, n = validated(value)
  if n == #s then return s:reverse() end
  local reversed = {}
  for _, cp in utf8.codes(s) do
    reversed[n] = utf8.char(cp)
    n = n - 1
  end
  return table.concat(reversed)
end

-- Load the larger Unicode tables only for non-ASCII input. A basic OC2
-- computer running OpenOS II with a single small RAM module has 2 MiB.
local function findRange(ranges, stride, cp)
  local lo, hi = 0, #ranges // stride - 1
  while lo <= hi do
    local mid = (lo + hi) // 2
    local p = mid * stride + 1
    if cp < ranges[p] then
      hi = mid - 1
    elseif cp > ranges[p + 1] then
      lo = mid + 1
    else
      return p
    end
  end
end

local function convert(value, name)
  if not value:find("[\128-\255]") then return string[name](value) end
  local map = require("oc1." .. name)
  local ranges = map.ranges
  local result = {}
  for _, cp in utf8.codes((validated(value))) do
    local part = map.exceptions[cp]
    if cp < 128 then
      part = string[name](string.char(cp))
    elseif not part then
      local p = findRange(ranges, 4, cp)
      if p and (cp - ranges[p]) % ranges[p + 2] == 0 then cp = cp + ranges[p + 3] end
      part = utf8.char(cp)
    end
    result[#result + 1] = part
  end
  return table.concat(result)
end

function unicode.upper(value) return convert(value, "upper") end
function unicode.lower(value) return convert(value, "lower") end

local wide
local function width(cp)
  if cp < 128 then return (cp > 0 and cp < 32 or cp == 127) and 2 or 1 end
  wide = wide or require("oc1.widths")
  return findRange(wide, 2, cp) and 2 or 1
end

function unicode.charWidth(value)
  if value == "" then return 0 end
  local ok, cp = pcall(utf8.codepoint, value)
  return width(ok and cp or 0xfffd)
end

function unicode.isWide(value)
  return unicode.charWidth(value) == 2
end

function unicode.wlen(value)
  if not value:find("[\1-\31\127-\255]") then return #value end
  local result = 0
  for _, cp in utf8.codes((validated(value))) do result = result + width(cp) end
  return result
end

-- wtrunc uses an exclusive column limit: wtrunc(s, width + 1) fits width.
function unicode.wtrunc(value, limit)
  if limit <= 1 then return "" end
  if not value:find("[\1-\31\127-\255]") then return value:sub(1, limit - 1) end
  local s, used = validated(value), 0
  for byte, cp in utf8.codes(s) do
    used = used + width(cp)
    if used >= limit then return s:sub(1, byte - 1) end
  end
  return s
end

return unicode
