-- SPDX-License-Identifier: MIT
-- OpenOS text helpers for OC1 scripts running under OpenOS II.
local unicode = require("oc1.unicode")
local text = {
  internal = {},
  syntax = {"^%d?>>?&%d+", "^%d?>>?", ">>?", "<%&%d+", "<", ";", "&&", "||?"}
}

function text.trim(value)
  local first = value:find("%S")
  return first and value:match(".*%S", first) or ""
end

function text.escapeMagic(s)
  return (s:gsub("([%(%)%.%%%+%-%*%?%[%]%^%$])", "%%%1"))
end

function text.removeEscapes(s)
  return (s:gsub("%%([%(%)%.%%%+%-%*%?%[%]%^%$])", "%1"))
end

-- Keep delimiters in precedence order. A token matched by an earlier
-- pattern cannot be split by a later one (e.g. ">>" as two ">" tokens).
local function pieces(input, delimiters, first, emit)
  if input == "" then return end
  if first > #delimiters then
    emit(input, false)
    return
  end
  local index = 1
  while index <= #input do
    local a, b = input:find(delimiters[first], index)
    if not a or b < a then
      pieces(input:sub(index), delimiters, first + 1, emit)
      return
    end
    pieces(input:sub(index, a - 1), delimiters, first + 1, emit)
    emit(input:sub(a, b), true)
    index = b + 1
  end
end

function text.split(input, delimiters, dropDelims, first)
  local result = {}
  pieces(input, delimiters, first or 1, function(part, separator)
    if not separator or not dropDelims then result[#result+1] = part end
  end)
  return result
end

-- Retain quote metadata for shell users that request doNotNormalize.
function text.internal.words(input, options)
  options = options or {}
  local quotes = options.quotes or {{"'","'",true},{'"','"'},{string.char(96),string.char(96)}}
  local words, word, part, quote, escape, start = {}, {}, nil, nil, false, nil
  local function append(s)
    if not part or part.qr ~= quote then
      part = {txt = "", qr = quote}
      word[#word+1] = part
    end
    part.txt = part.txt .. s
  end
  local function finish()
    if #word > 0 then words[#words+1] = word end
    word, part = {}, nil
  end
  local pos = 0
  for _, cp in utf8.codes(input) do
    local c = utf8.char(cp)
    pos = pos + 1
    if escape then
      if options.show_escapes or (quote and quote[2] ~= c) then append("\\") end
      append(c)
      escape = false
    elseif c == "\\" and not (quote and quote[3]) then
      escape = true
    elseif quote then
      if c == quote[2] then
        quote, part = nil, nil
      else
        append(c)
      end
    elseif c:match("%s") then
      finish()
    else
      for _, rule in ipairs(quotes) do
        if rule[1] == c then
          quote, start = rule, pos
          break
        end
      end
      append(quote and "" or c)
    end
  end
  if quote then return nil, "unclosed quote at index " .. start end
  finish()
  return words
end

function text.internal.splitWords(words, delimiters)
  local out = {}
  for _, word in ipairs(words) do
    local current
    local function add(part, separator)
      if not current or separator then
        current = {}
        out[#out+1] = current
      end
      current[#current+1] = part
      if separator then current = nil end
    end
    for _, part in ipairs(word) do
      if part.qr then
        add(part)
      else
        pieces(part.txt, delimiters, 1, function(s, separator) add({txt=s}, separator) end)
      end
    end
  end
  return out
end

function text.internal.normalize(words, omitQuotes)
  local result = {}
  for _, word in ipairs(words) do
    local parts = {}
    for _, part in ipairs(word) do
      local q = not omitQuotes and part.qr
      parts[#parts+1] = q and (q[1] .. part.txt .. q[2]) or part.txt
    end
    result[#result+1] = table.concat(parts)
  end
  return result
end

function text.internal.tokenize(value, options)
  local words, reason = text.internal.words(value, options)
  if not words then return nil, reason end
  return text.internal.splitWords(words, options and options.delimiters or text.syntax)
end

function text.tokenize(value, options)
  local words, reason = text.internal.tokenize(value, options)
  if not words then return nil, reason end
  if options and options.doNotNormalize then return words end
  return text.internal.normalize(words)
end

function text.detab(value, tabWidth)
  tabWidth = tabWidth or 8
  assert(tabWidth > 0, "positive tab width expected")
  return (value:gsub("([^\n]-)\t", function(part)
    return part .. (" "):rep(tabWidth - unicode.wlen(part) % tabWidth)
  end))
end

function text.padLeft(value, length)
  value = value or ""
  return (" "):rep(length - unicode.wlen(value)) .. value
end

function text.padRight(value, length)
  value = value or ""
  return value .. (" "):rep(length - unicode.wlen(value))
end

function text.wrap(value, width, maxWidth)
  maxWidth = maxWidth or width
  local line, nl = value:match("^([^\r\n]*)(\r?\n?)")
  local count = unicode.wlen(line)
  if count > width then
    local prefix = unicode.wtrunc(line, width)
    local boundary = prefix:match("^(.*[^a-zA-Z0-9._()='" .. string.char(96) .. "])")
    if boundary or count > maxWidth then
      prefix = boundary or prefix
      if prefix == "" and width >= maxWidth then prefix = unicode.sub(line, 1, 1) end
      return prefix, value:sub(#prefix + 1), true
    end
    return "", value, true
  end
  local nextByte = #line + #nl + 1
  return line, nextByte <= #value and value:sub(nextByte) or nil, nl ~= ""
end

function text.wrappedLines(value, width, maxWidth)
  maxWidth = maxWidth or width
  assert(width > 0 and maxWidth > 0, "positive width expected")
  return function()
    if value == nil then return end
    local line
    line, value = text.wrap(value, width, maxWidth)
    width = maxWidth
    return line
  end
end

return text
