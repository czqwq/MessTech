-- SPDX-License-Identifier: MIT
-- Stable, machine-local component names for peripherals without their own UUID.
-- These addresses are identifiers only. The server verifies all access to hardware.
return function(host, name)
  local source = host .. "\0" .. name
  local h = {}
  for i = 1, 4 do
    local v = 2166136261 ~ i
    for j = 1, #source do
      v = ((v ~ source:byte(j)) * 16777619) & 0xffffffff
    end
    h[i] = v
  end
  return ("%08x-%04x-%04x-%04x-%04x%08x"):format(
    h[1], h[2] >> 16, (h[2] & 0xfff) | 0x4000,
    ((h[3] >> 16) & 0x3fff) | 0x8000, h[3] & 0xffff, h[4])
end
