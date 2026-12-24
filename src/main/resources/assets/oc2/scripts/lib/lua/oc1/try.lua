-- SPDX-License-Identifier: MIT
-- Optional RPCs may fail when hardware disappears. Never consume a control
-- transfer from the OpenOS II scheduler while handling a device error.
local function check(ok, value, ...)
  local term = package.loaded.term
  if not ok and term and term.systemError and term.systemError(value) then error(value, 0) end
  return ok, value, ...
end

return function(fn, ...)
  return check(pcall(fn, ...))
end
