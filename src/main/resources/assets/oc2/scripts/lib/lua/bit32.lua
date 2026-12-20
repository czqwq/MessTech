-- SPDX-License-Identifier: MIT
-- Lua 5.2 bit32 compatibility on the 64-bit integer VM in OpenOS II.
local bit32, mask = {}, 0xffffffff

local function fold(value, op, ...)
  for i = 1, select("#", ...) do
    value = op(value, (select(i, ...)))
  end
  return value & mask
end

function bit32.band(...) return fold(mask, function(a, b) return a & b end, ...) end
function bit32.bor(...) return fold(0, function(a, b) return a | b end, ...) end
function bit32.bxor(...) return fold(0, function(a, b) return a ~ b end, ...) end
function bit32.bnot(value) return (~value) & mask end
function bit32.btest(...) return bit32.band(...) ~= 0 end

function bit32.lshift(value, by) return ((value & mask) << by) & mask end
function bit32.rshift(value, by) return ((value & mask) >> by) & mask end
function bit32.arshift(value, by)
  value = value & mask
  if by <= 0 or value < 0x80000000 then return bit32.rshift(value, by) end
  if by >= 32 then return mask end
  return ((value | ~mask) >> by) & mask
end

function bit32.lrotate(value, by)
  value, by = value & mask, by & 31
  return ((value << by) | (value >> (32 - by))) & mask
end
function bit32.rrotate(value, by) return bit32.lrotate(value, -by) end

local function fieldMask(field, width)
  width = width or 1
  assert(field >= 0 and width > 0 and field <= 32 - width, "invalid field or width")
  return (1 << width) - 1
end
function bit32.extract(value, field, width)
  return (value >> field) & fieldMask(field, width)
end
function bit32.replace(value, replacement, field, width)
  local bits = fieldMask(field, width) << field
  return ((value & ~bits) | ((replacement << field) & bits)) & mask
end

return bit32
