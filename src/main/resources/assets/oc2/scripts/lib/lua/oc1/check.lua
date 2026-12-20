-- SPDX-License-Identifier: MIT
return function(index, value, ...)
  local actual = type(value)
  local n = select("#", ...)
  for i = 1, n do
    if actual == select(i, ...) then return end
  end
  error(("bad argument #%d (%s expected, got %s)"):format(
    index, table.concat({...}, " or "), actual), 3)
end
