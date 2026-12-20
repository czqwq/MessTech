-- SPDX-License-Identifier: MIT
-- OC1 buffer API. Raw filesystem reads are byte-counted and may be short.
local buffer = {}
local file = {__index = buffer, __metatable = "file"}

function buffer.new(mode, stream)
  local flags = {}
  for flag in (mode or "r"):gmatch(".") do flags[flag] = true end
  return setmetatable({
    stream = stream, mode = flags, closed = false, tty = stream.tty or false,
    bufferRead = "", bufferWrite = "", bufferMode = "full", bufferSize = 2048,
    readTimeout = math.huge
  }, file)
end

function buffer:flush()
  if self.closed then return nil, "file is closed" end
  if self.bufferWrite ~= "" then
    local ok, err = self.stream:write(self.bufferWrite)
    if not ok then return nil, err or "failed to write" end
    self.bufferWrite = ""
  end
  if self.stream.flush then
    local ok, err = self.stream:flush()
    if not ok and err then return nil, err end
  end
  return self
end

function buffer:close()
  if self.closed then return nil, "file is closed" end
  local ok, err = true
  if self.mode.w or self.mode.a then ok, err = self:flush() end
  self.closed = true
  if self.registry then
    self.registry[self] = nil
    self.registry = nil
  end
  local closed, reason = self.stream:close()
  if not ok then return nil, err end
  if reason then return nil, reason end
  return closed ~= false
end
file.__close = function(self)
  if not self.closed then self:close() end
end

function buffer:setvbuf(mode, size)
  mode, size = mode or self.bufferMode, size or self.bufferSize
  assert(mode == "no" or mode == "line" or mode == "full", "invalid buffer mode")
  assert(math.tointeger(size) and size >= 0, "invalid buffer size")
  local ok, err = self:flush()
  if not ok then return nil, err end
  self.bufferMode, self.bufferSize = mode, size
  return mode, size
end

function buffer:write(...)
  if self.closed then return nil, "file is closed" end
  if not (self.mode.w or self.mode.a) then return nil, "file not open for writing" end
  for i = 1, select("#", ...) do
    local value = select(i, ...)
    if type(value) == "number" then value = tostring(value) end
    assert(type(value) == "string", "string expected")
    if self.bufferMode == "no" or #value > self.bufferSize then
      local flushed, reason = self:flush()
      if not flushed then return nil, reason end
      local ok, err = self.stream:write(value)
      if not ok then return nil, err or "failed to write" end
    else
      self.bufferWrite = self.bufferWrite .. value
    end
    if self.bufferMode == "no" or #self.bufferWrite >= self.bufferSize or
        (self.bufferMode == "line" and value:find("\n", 1, true)) then
      local ok, err = self:flush()
      if not ok then return nil, err end
    end
  end
  return self
end

function buffer:getTimeout() return self.readTimeout end
function buffer:setTimeout(value)
  self.readTimeout = assert(tonumber(value), "invalid timeout")
end

local function deadline(self)
  if self.readTimeout ~= math.huge then
    return require("oc1.computer").uptime() + self.readTimeout
  end
end

local function fill(self, limit)
  if self.closed then return nil, "file is closed" end
  if limit and require("oc1.computer").uptime() > limit then error("timeout") end
  local data, err = self.stream:read(math.max(1, self.bufferSize))
  if not data or data == "" then return nil, err end
  self.bufferRead = self.bufferRead .. data
  return true
end

local function take(self, bytes)
  local data = self.bufferRead:sub(1, bytes)
  self.bufferRead = self.bufferRead:sub(bytes + 1)
  return data
end

function buffer:readLine(chop, limit)
  limit = limit or deadline(self)
  local parts = {}
  while true do
    local at = self.bufferRead:find("[\r\n]")
    if at then
      if self.bufferRead:sub(at) == "\r" then
        local _, err = fill(self, limit)
        if err then return nil, err end
      end
      local crlf = self.bufferRead:sub(at, at + 1) == "\r\n"
      local line = take(self, crlf and at + 1 or at)
      parts[#parts + 1] = chop and line:sub(1, at - 1) or line
      return table.concat(parts)
    end
    if #self.bufferRead > 0 then parts[#parts + 1] = take(self, #self.bufferRead) end
    local ok, err = fill(self, limit)
    if not ok then
      if err then return nil, err end
      return #parts > 0 and table.concat(parts) or nil
    end
  end
end

-- Keep an incomplete UTF-8 character buffered until the next raw read.
local function prefix(bytes, count, binary, eof)
  if binary then
    local n = math.min(count, #bytes)
    return n, n
  end
  local pos, chars = 1, 0
  while pos <= #bytes and chars < count do
    local b = bytes:byte(pos)
    local n = b < 0xc2 and 1 or b < 0xe0 and 2 or b < 0xf0 and 3 or b < 0xf5 and 4 or 1
    if pos + n - 1 > #bytes then
      if not eof then break end
      n = 1
    end
    for i = 1, n - 1 do
      local nextByte = bytes:byte(pos + i)
      if nextByte < 0x80 or nextByte >= 0xc0 then n = 1 break end
    end
    pos, chars = pos + n, chars + 1
  end
  return pos - 1, chars
end

local function readCount(self, count, limit, all)
  local parts, eof = {}, false
  if not all and count == 0 then return "" end
  while count > 0 do
    local bytes, chars = prefix(self.bufferRead, count, self.mode.b or all, eof)
    if bytes > 0 then parts[#parts + 1] = take(self, bytes) end
    count = count - chars
    if eof or count <= 0 then break end
    local ok, err = fill(self, limit)
    if err then return nil, err end
    eof = not ok
  end
  if not all and #parts == 0 then return nil end
  return table.concat(parts)
end

local function readNumber(self, limit)
  while not self.bufferRead:find("%S") do
    self.bufferRead = ""
    local ok, err = fill(self, limit)
    if not ok then return nil, err end
  end
  self.bufferRead = self.bufferRead:gsub("^%s+", "")
  while #self.bufferRead < 200 and not self.bufferRead:find("[^%xXxPp+%.%-]") do
    local ok, err = fill(self, limit)
    if err then return nil, err end
    if not ok then break end
  end
  local data = self.bufferRead:sub(1, 200)
  local first = data:match("^[+-]?0[xX]%x*%.?%x*")
  local exponent = first and "^[pP][+-]?%d+" or "^[eE][+-]?%d+"
  first = first or data:match("^[+-]?%d*%.?%d*")
  local value = first .. (data:match(exponent, #first + 1) or "")
  if not tonumber(value) then return nil end
  return tonumber(take(self, #value))
end

local function readOne(self, format, limit)
  if type(format) == "number" then return readCount(self, format, limit, false) end
  if format == "l" or format == "*l" then return self:readLine(true, limit) end
  if format == "L" or format == "*L" then return self:readLine(false, limit) end
  if format == "a" or format == "*a" then return readCount(self, math.huge, limit, true) end
  if format == "n" or format == "*n" then return readNumber(self, limit) end
  error("invalid read format")
end

function buffer:read(...)
  if self.closed then return nil, "file is closed" end
  if not self.mode.r then return nil, "file not open for reading" end
  local limit, n = deadline(self), select("#", ...)
  if n == 0 then return self:readLine(true, limit) end
  local values = {}
  for i = 1, n do
    local value, err = readOne(self, select(i, ...), limit)
    if err then return nil, err end
    values[i] = value
    if value == nil then return table.unpack(values, 1, i) end
  end
  return table.unpack(values, 1, n)
end

function buffer:lines(...)
  local formats = table.pack(...)
  return function()
    local values = table.pack(self:read(table.unpack(formats, 1, formats.n)))
    if values[1] == nil and values[2] then error(values[2]) end
    return table.unpack(values, 1, values.n)
  end
end

function buffer:seek(whence, offset)
  if self.closed then return nil, "file is closed" end
  whence, offset = whence or "cur", offset or 0
  if self.mode.w or self.mode.a then
    local ok, err = self:flush()
    if not ok then return nil, err end
  elseif whence == "cur" then
    offset = offset - #self.bufferRead
  end
  local n, err = self.stream:seek(whence, offset)
  if n then self.bufferRead = "" end
  return n, err
end

function buffer:size()
  local data = self.bufferRead
  local n = self.mode.b and #data or utf8.len(data) or #data
  return n + (self.stream.size and self.stream:size() or 0)
end

return buffer
