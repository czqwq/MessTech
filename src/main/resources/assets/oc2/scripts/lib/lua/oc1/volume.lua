-- SPDX-License-Identifier: MIT
-- Adapt the guest kernel's mount records to OC1 filesystem components.
-- All paths are relative to the guest. Never map a device to a host file.
local kernel = rawget(_G, "fs")
local volume = {}
local mounts, hostId = {}, nil

local function segments(path)
  local parts = {}
  for part in path:gmatch("[^/\\]+") do
    if part == ".." then
      parts[#parts] = nil
    elseif part ~= "." then
      parts[#parts + 1] = part
    end
  end
  return parts
end
volume.segments = segments

local function join(root, path)
  local relative = table.concat(segments(path), "/")
  if relative == "" then return root end
  return (root == "/" and "" or root) .. "/" .. relative
end
volume.join = join

function volume.inside(root, path)
  return root == "/" or path == root or path:sub(1, #root + 1) == root .. "/"
end

local function mkdir(path)
  if path == "/" or kernel.lstat(path) then
    return nil, "file or directory with that name already exists"
  end
  local built = ""
  for part in path:gmatch("[^/]+") do
    built = built .. "/" .. part
    local entry = kernel.stat(built)
    if entry and entry.kind ~= "directory" then return nil, "not a directory" end
    if not entry then
      local ok, err = kernel.mkdir(built)
      if not ok then return nil, err end
    end
  end
  return true
end

-- Resolve ancestors before checking the mount table. Keep the final name
-- intact so removing or moving a link operates on the link, never its target.
local function mutableEntry(root, path)
  if path == root then return nil, "mount point is busy" end
  local parent, name = path:match("^(.*)/([^/]+)$")
  local dir, err = kernel.realpath(parent == "" and "/" or parent)
  if not dir then return nil, err end
  path = join(dir, name)
  if not volume.inside(root, path) then return nil, "different filesystem" end
  for _, mount in ipairs(kernel.mounts()) do
    if mount.path and not mount.unmounted then
      if volume.inside(path, mount.path) then return nil, "mount point is busy" end
      if #mount.path > #root and volume.inside(mount.path, path) then
        return nil, "different filesystem"
      end
    end
  end
  return path
end

local function remove(path)
  local function visit(name)
    local stat, reason = kernel.lstat(name)
    if not stat then return nil, reason end
    if stat.kind == "directory" then
      local files, err = kernel.list(name)
      if not files then return nil, err end
      for _, child in ipairs(files) do
        child = child:gsub("/$", "")
        if child == "" or child == "." or child == ".." or child:find("/", 1, true) then
          return nil, "invalid directory entry"
        end
        local ok, why = visit(name .. "/" .. child)
        if not ok then return nil, why end
      end
    end
    return kernel.remove(name)
  end
  return visit(path)
end

local function nativeVolume(info)
  local root = info.path
  local record = {info = info}
  -- The OC2 system address is supplied lazily by the component scanner.
  -- Ordinary filesystem accesses must not require a device bus round trip.
  local proxy = setmetatable({type = "filesystem", slot = -1}, {
    __index = function(t, key)
      if key == "address" then
        if not hostId then require("component").list("filesystem", true) end
        local address = require("oc1.address")(hostId, "filesystem:" .. root)
        rawset(t, key, address)
        return address
      end
    end
  })
  record.proxy = proxy
  local function current()
    for _, m in ipairs(kernel.mounts()) do
      if m.path == root and m.index == info.index and m.generation == info.generation then
        return m
      end
    end
    return nil, "medium changed"
  end
  function proxy.isReadOnly()
    local m = current()
    return not m or not not m.readOnly
  end
  function proxy.getLabel()
    local m = current()
    return m and m.label
  end
  function proxy.setLabel(label)
    local m, err = current()
    if not m then return nil, err end
    local dev = require("medium").device(m)
    if not dev or m.readOnly then return nil, "filesystem is readonly" end
    return kernel.label(dev, label or "", m.generation)
  end
  function proxy.spaceTotal()
    local m = current()
    return m and m.size or 0
  end
  function proxy.spaceUsed()
    local m = current()
    return m and m.size and m.free and m.size - m.free or 0
  end
  function proxy.exists(path) return current() ~= nil and kernel.lstat(join(root, path)) ~= nil end
  function proxy.isDirectory(path)
    if not current() then return false end
    local stat = kernel.stat(join(root, path))
    return stat ~= nil and stat.kind == "directory"
  end
  function proxy.list(path)
    if not current() then return nil, "medium changed" end
    local names, kinds = kernel.list(join(root, path))
    if not names then return nil, kinds end
    for i, name in ipairs(names) do
      if kinds and kinds[name] == "directory" and name:sub(-1) ~= "/" then
        names[i] = name .. "/"
      end
    end
    return names
  end
  function proxy.size(path)
    if not current() then return 0 end
    local stat = kernel.stat(join(root, path))
    return stat and stat.kind ~= "directory" and stat.size or 0
  end
  function proxy.lastModified(path)
    if not current() then return 0 end
    local stat = kernel.stat(join(root, path))
    return stat and stat.mtime and stat.mtime * 1000 or 0
  end
  function proxy.makeDirectory(path)
    if proxy.isReadOnly() then return nil, "filesystem is readonly" end
    return mkdir(join(root, path))
  end
  function proxy.rename(from, to)
    if proxy.isReadOnly() then return nil, "filesystem is readonly" end
    local src, err = mutableEntry(root, join(root, from))
    if not src then return nil, err end
    local dst, reason = mutableEntry(root, join(root, to))
    if not dst then return nil, reason end
    return kernel.rename(src, dst)
  end
  function proxy.remove(path)
    if proxy.isReadOnly() then return nil, "filesystem is readonly" end
    local target, err = mutableEntry(root, join(root, path))
    if not target then return nil, err end
    return remove(target)
  end

  -- A handle belongs to one filesystem only. Do not retain open files once
  -- their handles become unreachable.
  local files = setmetatable({}, {__mode = "k"})
  function proxy.open(path, mode)
    mode = mode or "r"
    if not mode:match("^[rwa]b?$") then return nil, "invalid mode" end
    local m, why = current()
    if not m then return nil, why end
    if m.readOnly and mode:sub(1, 1) ~= "r" then return nil, "filesystem is readonly" end
    local file, err = io.open(join(root, path), mode)
    if not file then return nil, err end
    local handle = {}
    files[handle] = file
    return handle
  end
  function proxy.read(handle, count)
    local file = files[handle]
    if not file then return nil, "bad file descriptor" end
    -- Match OpenComputers' default maxReadBuffer, including read(math.huge).
    return file:read(math.max(0, math.min(2048, count)))
  end
  function proxy.write(handle, bytes)
    local file = files[handle]
    if not file then return nil, "bad file descriptor" end
    local ok, err = file:write(bytes)
    if not ok then return nil, err end
    return true
  end
  function proxy.seek(handle, whence, offset)
    local file = files[handle]
    if not file then return nil, "bad file descriptor" end
    return file:seek(whence or "cur", offset or 0)
  end
  function proxy.close(handle)
    local file = files[handle]
    if not file then return nil, "bad file descriptor" end
    files[handle] = nil
    return file:close()
  end
  function record.flush(handle)
    local file = files[handle]
    if not file then return nil, "bad file descriptor" end
    return file:flush()
  end
  return record
end

function volume.mounts(host)
  hostId = host or hostId
  if not kernel or not kernel.mounts then return {} end
  local current = {}
  for _, info in ipairs(kernel.mounts()) do
    if info.path and not info.unmounted and info.medium ~= "blank" and info.medium ~= "unknown"
        and info.medium ~= "unsupported" then
      local old = mounts[info.path]
      if not old or old.info.generation ~= info.generation or old.info.index ~= info.index then
        old = nativeVolume(info)
      end
      current[info.path] = old
    end
  end
  mounts = current
  return current
end

return volume
