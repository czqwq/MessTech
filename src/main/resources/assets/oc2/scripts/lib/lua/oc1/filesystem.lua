-- SPDX-License-Identifier: MIT
-- OC1 paths and streams over OpenOS II's guest filesystems and OC peripherals.
local volume = require("oc1.volume")
local kernel = rawget(_G, "fs")
local filesystem = {segments = volume.segments}
local bindMounts = {}
local views = setmetatable({}, {__mode = "k"})
local opened = setmetatable({}, {__mode = "k"})

local function owner()
  local files = package.loaded["oc1.io"]
  local scope = files and files._scope()
  if scope then return scope end
  local system = package.loaded.system
  local streams = system and system.streams and system.streams()
  return streams and (streams.process or streams) or filesystem
end

-- A remote filesystem descriptor belongs to the OC node until explicitly
-- closed. A forgotten raw fs.open() handle must not leak into the next job.
function filesystem._restore()
  local key = owner()
  local files = opened[key]
  if files then
    opened[key] = nil
    for file in pairs(files) do pcall(file.close, file) end
  end
end

function filesystem.canonical(path)
  return (path:sub(1, 1) == "/" and "/" or "") .. table.concat(volume.segments(path), "/")
end

function filesystem.concat(...)
  return filesystem.canonical(table.concat({...}, "/"))
end

function filesystem.name(path)
  local parts = volume.segments(path)
  return parts[#parts]
end

function filesystem.path(path)
  local parts = volume.segments(path)
  if #parts < 2 then return "/" end
  local base = table.concat(parts, "/", 1, #parts - 1) .. "/"
  return path:sub(1, 1) == "/" and "/" .. base or base
end

local function absolute(path)
  return volume.join("/", path)
end

local function find(path)
  local point, record
  local function search(collection)
    for root, entry in pairs(collection) do
      if (not point or #root > #point) and volume.inside(root, path) then
        point, record = root, entry
      end
    end
  end
  search(bindMounts)
  search(volume.mounts())
  if not record then return nil, "no such file system" end
  return record.proxy, point, path:sub(#point + (point == "/" and 1 or 2)), record
end

function filesystem.get(path)
  local proxy, root = find(absolute(path))
  return proxy, root
end

-- The guest kernel cannot see OC1 network disks or directory binds. Keep
-- native loadfile() for ordinary guest files and use the proxy for these.
function filesystem._bound(path)
  for root in pairs(bindMounts) do
    if volume.inside(root, path) then return true end
  end
  return false
end

function filesystem.mounts()
  local pending = {}
  for path, record in pairs(volume.mounts()) do pending[path] = record.proxy end
  for path, record in pairs(bindMounts) do pending[path] = record.proxy end
  return function()
    local path, proxy = next(pending)
    if path then
      pending[path] = nil
      return proxy, path
    end
  end
end

-- Map aliases back to their native path only for guest kernel operations
-- (symbolic links and same-file checks). Never resolve OC network paths locally.
local function source(path)
  local proxy, _, tail = find(path)
  if not proxy then return nil end
  while views[proxy] do
    local view = views[proxy]
    proxy, tail = view.source, volume.join(view.prefix, tail):sub(2)
  end
  return proxy, tail
end

local function physical(path)
  local proxy, tail = source(path)
  for root, mounted in pairs(volume.mounts()) do
    if proxy == mounted.proxy then return volume.join(root, tail) end
  end
end

function filesystem.realPath(path)
  local name = absolute(path)
  local visited = {}
  while true do
    local native = physical(name)
    if not native or native ~= name then return name end
    local real = kernel.realpath(name)
    if real then return real end
    -- OC1 also resolves paths whose final component has not yet been created,
    -- including a link to a new file. Preserve the unresolved suffix.
    local suffix = ""
    while name ~= "/" and not kernel.lstat(name) do
      suffix = "/" .. filesystem.name(name) .. suffix
      name = filesystem.canonical(filesystem.path(name))
    end
    local prefix, err = kernel.realpath(name)
    if prefix then return volume.join(prefix, suffix) end
    local link, target = filesystem.isLink(name)
    if not link or not target then return nil, err end
    if visited[name] then return nil, "link cycle detected" end
    visited[name] = true
    if target:sub(1, 1) ~= "/" then target = filesystem.concat(filesystem.path(name), target) end
    name = volume.join(absolute(target), suffix)
  end
end

function filesystem.isLink(path)
  local native = physical(absolute(path))
  if native then
    local entry = kernel.lstat(native)
    if entry and entry.kind == "link" then return true, kernel.readlink(native) end
  end
  return false
end

function filesystem.link(target, path)
  local name = absolute(path)
  local native = physical(name)
  if not native then return nil, "symbolic links unavailable on this filesystem" end
  if filesystem.get(name).isReadOnly() then return nil, "filesystem is readonly" end
  return kernel.symlink(target, native)
end

local function hasChildren(path)
  for root in pairs(bindMounts) do
    if volume.inside(path, root) then return true end
  end
  return false
end

function filesystem.exists(path)
  local name = absolute(path)
  local proxy, _, tail = find(name)
  return hasChildren(name) or (proxy and (tail == "" or proxy.exists(tail))) or false
end

function filesystem.isDirectory(path)
  local name = absolute(path)
  local proxy, _, tail = find(name)
  return hasChildren(name) or (proxy and (tail == "" or proxy.isDirectory(tail))) or false
end

function filesystem._entries(path)
  local name = absolute(path)
  local proxy, _, tail = find(name)
  local pending = {}
  local children, reason
  if proxy then children, reason = proxy.list(tail) end
  if not children and not hasChildren(name) then return nil, reason or "not a directory" end
  for _, child in ipairs(children or {}) do
    pending[child:gsub("/$", "")] = child
  end
  for root in pairs(bindMounts) do
    if name ~= root and volume.inside(name, root) then
      local child = root:sub(#name + 1):match("[^/]+")
      pending[child] = child .. "/"
    end
  end
  return function()
    local key, value = next(pending)
    if key then pending[key] = nil end
    return value
  end
end

function filesystem.list(path)
  return filesystem._entries(path) or function() end
end

for _, key in ipairs({"size", "lastModified"}) do
  filesystem[key] = function(path)
    local proxy, _, tail = find(absolute(path))
    return proxy and tail ~= "" and proxy[key](tail) or 0
  end
end

function filesystem.makeDirectory(path)
  local name = absolute(path)
  local proxy, reason, tail = find(name)
  if not proxy then return nil, reason end
  if tail == "" or hasChildren(name) then return nil, "directory already exists" end
  return proxy.makeDirectory(tail)
end

function filesystem.remove(path)
  local name = absolute(path)
  local proxy, reason, tail = find(name)
  if not proxy then return nil, reason end
  if tail == "" or hasChildren(name) then return nil, "mount point is busy" end
  return proxy.remove(tail)
end

local Stream = {}
Stream.__index = Stream

function Stream:read(count)
  if not self.handle then return nil, "file is closed" end
  return self.fs.read(self.handle, count)
end

function Stream:write(bytes)
  if not self.handle then return nil, "file is closed" end
  return self.fs.write(self.handle, bytes)
end

function Stream:flush()
  if not self.handle then return nil, "file is closed" end
  if self.flushHandle then return self.flushHandle(self.handle) end
  return true
end

function Stream:seek(whence, offset)
  if not self.handle then return nil, "file is closed" end
  return self.fs.seek(self.handle, whence or "cur", offset or 0)
end

function Stream:close()
  local handle = self.handle
  if not handle then return nil, "file is closed" end
  self.handle = nil
  self.registry[self] = nil
  local ok, err = self.fs.close(handle)
  if err then return nil, err end
  return ok ~= false
end
Stream.__close = Stream.close

function filesystem.open(path, mode)
  mode = mode or "r"
  if not mode:match("^[rwa]b?$") then return nil, "invalid mode" end
  local proxy, reason, tail, record = find(absolute(path))
  if not proxy then return nil, reason end
  if tail == "" or proxy.isDirectory(tail) then return nil, "is a directory" end
  local handle, err = proxy.open(tail, mode)
  if not handle then return nil, err end
  local key = owner()
  opened[key] = opened[key] or {}
  local file = setmetatable({fs = proxy, handle = handle, flushHandle = record.flush,
    sourceAddress = record.sourceAddress, registry = opened[key]}, Stream)
  opened[key][file] = true
  return file
end

local function sameFile(from, to)
  if from == to then return true end
  local a, b = physical(from), physical(to)
  if a and b then
    if a == b then return true end
    local first = kernel.realpath(a)
    if first and first == kernel.realpath(b) then return true end
    local x, y = kernel.stat(a), kernel.stat(b)
    return x and y and x.ino and x.ino == y.ino and filesystem.get(a) == filesystem.get(b)
  end
  local old, src = source(from)
  local new, dst = source(to)
  return old and new and src == dst and (old == new or old.address == new.address)
end

-- cp/mv must check the backing path of a directory bind too. A new target
-- may not exist, so resolve its parent even if realpath(target) fails.
function filesystem._contains(parent, child)
  local function location(name)
    local path = physical(name)
    return source(path and filesystem.realPath(path) or name)
  end
  local src, first = location(parent)
  local dst, second = location(child)
  if not src or not dst then return false end
  return (src == dst or src.address == dst.address) and volume.inside("/" .. first, "/" .. second)
end

function filesystem._sameFile(from, to)
  return sameFile(absolute(from), absolute(to))
end

function filesystem._removeEmpty(path)
  local items, reason = filesystem._entries(path)
  if not items then return nil, reason end
  if items() then return nil, "directory not empty" end
  if hasChildren(path) then return nil, "mount point is busy" end
  local proxy, _, tail = find(path)
  if not proxy or tail == "" then return nil, "mount point is busy" end
  if proxy.isReadOnly() then return nil, "filesystem is readonly" end
  local native = physical(path)
  if native then return kernel.remove(native) end
  return proxy.remove(tail)
end

function filesystem.copy(from, to)
  local src, target = absolute(from), absolute(to)
  if sameFile(src, target) then return nil, "source and destination are the same file" end
  local input, reason = filesystem.open(src, "rb")
  if not input then return nil, reason end
  local output, err = filesystem.open(target, "wb")
  if not output then input:close() return nil, err end
  while true do
    local data, readError = input:read(2048)
    if not data or data == "" then reason = readError break end
    local written, writeError = output:write(data)
    if not written then reason = writeError or "failed to write" break end
  end
  input:close()
  local closed, closeError = output:close()
  if reason or not closed then return nil, reason or closeError end
  return true
end

function filesystem.rename(from, to)
  local src, dst = absolute(from), absolute(to)
  local old, reason, a = find(src)
  if not old then return nil, reason end
  local new, err, b = find(dst)
  if not new then return nil, err end
  if a == "" or b == "" or hasChildren(src) or hasChildren(dst) then
    return nil, "mount point is busy"
  end
  if old == new then return old.rename(a, b) end
  if old.isReadOnly() or new.isReadOnly() then return nil, "filesystem is readonly" end
  local link, target = filesystem.isLink(src)
  local copied, why
  if link then
    copied, why = filesystem.link(target, dst)
  else
    copied, why = filesystem.copy(src, dst)
  end
  if not copied then return nil, why end
  return filesystem.remove(src)
end

local function wrap(proxy, prefix, readonly, name)
  if prefix == "" and not readonly then return proxy end
  local function denied() return nil, "filesystem is readonly" end
  local function resolve(path)
    return volume.join("/" .. prefix, path):sub(2)
  end
  local view = {address = name or proxy.address, type = name and "filesystem_bind" or "filesystem"}
  for _, key in ipairs({"exists", "isDirectory", "list", "lastModified", "size"}) do
    view[key] = function(path) return proxy[key](resolve(path)) end
  end
  for _, key in ipairs({"spaceTotal", "spaceUsed", "getLabel", "read", "seek", "close"}) do
    view[key] = proxy[key]
  end
  function view.isReadOnly() return readonly or proxy.isReadOnly() end
  function view.open(path, mode)
    if readonly and (mode or "r"):sub(1, 1) ~= "r" then return denied() end
    return proxy.open(resolve(path), mode or "r")
  end
  view.write = readonly and denied or proxy.write
  view.setLabel = (readonly or name) and denied or proxy.setLabel
  for _, method in ipairs({"makeDirectory", "remove"}) do
    view[method] = readonly and denied or function(path)
      return proxy[method](resolve(path))
    end
  end
  view.rename = readonly and denied or function(a, b) return proxy.rename(resolve(a), resolve(b)) end
  views[view] = {source = proxy, prefix = "/" .. prefix}
  return view
end

function filesystem.proxy(filter, options)
  options = options or {}
  local proxy, prefix, name
  if options.bind then
    name = absolute(filter)
    if not filesystem.isDirectory(name) then return nil, "must bind to a directory" end
    local device, _, tail = find(name)
    proxy, prefix = device, tail
  else
    for _, record in pairs(volume.mounts()) do
      local p = record.proxy
      if p.address:sub(1, #filter) == filter or p.getLabel() == filter then proxy = p break end
    end
    if not proxy then
      local component = require("component")
      for address in component.list("filesystem", true) do
        if address:sub(1, #filter) == filter or component.invoke(address, "getLabel") == filter then
          proxy = component.proxy(address)
          break
        end
      end
    end
  end
  if not proxy then return nil, "no such file system" end
  return wrap(proxy, prefix or "", options.readonly or options.ro, name)
end

function filesystem.mount(proxy, path)
  local name = absolute(path)
  if type(proxy) == "string" then proxy = filesystem.proxy(proxy) end
  if type(proxy) ~= "table" or not proxy.address then return nil, "no such file system" end
  if bindMounts[name] or volume.mounts()[name] then return nil, "mount point is busy" end
  if filesystem.exists(name) and not filesystem.isDirectory(name) then
    return nil, "mount point is not a directory"
  end
  local device = proxy
  while views[device] do device = views[device].source end
  -- Remember the actual disk behind read-only views and nested directory binds.
  local record = {proxy = proxy, sourceAddress = rawget(device, "address")}
  for _, mounted in pairs(volume.mounts()) do
    if mounted.proxy == device then
      record.flush, record.sourceAddress = mounted.flush, nil
      break
    end
  end
  bindMounts[name] = record
  return true
end

-- Called only by native OC discovery. Do not route a disconnect through
-- umount(), which can also physically unmount an OpenOS II volume.
function filesystem._disconnected(address)
  if type(address) ~= "string" then return end
  local shell = package.loaded["oc1.shell"]
  local cwd = shell and shell.getWorkingDirectory()
  local current = cwd and select(4, find(absolute(cwd)))
  for path, record in pairs(bindMounts) do
    if record.sourceAddress == address then
      bindMounts[path] = nil
      if current == record then shell.setWorkingDirectory("/") end
    end
  end
  -- A replacement disk can reuse the address and handle number. Never
  -- send a late read, write or close from a previous mount to that disk.
  for _, files in pairs(opened) do
    for file in pairs(files) do
      if file.sourceAddress == address then file.handle, files[file] = nil, nil end
    end
  end
end

function filesystem.umount(target)
  local path = type(target) == "string" and absolute(target)
  local changed = false
  for name, record in pairs(bindMounts) do
    if name == path or record.proxy == target or record.proxy.address == target then
      bindMounts[name], changed = nil, true
    end
  end
  if changed then return true end
  for name, record in pairs(volume.mounts()) do
    if name ~= "/" and (name == path or record.proxy == target or record.proxy.address == target) then
      local device = require("medium").device(record.info)
      if device then return kernel.unmount(device, record.info.generation) end
    end
  end
  return false
end

return filesystem
