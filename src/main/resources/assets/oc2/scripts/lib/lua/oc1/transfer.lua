-- SPDX-License-Identifier: MIT
-- tools/transfer for OpenOS cp and mv. Work through the OC filesystem so a
-- transfer can span a guest disk, a directory bind and an OC network drive.
local fs = require("oc1.filesystem")
local shell = require("oc1.shell")
local io = require("oc1.io")
local transfer = {}

local function equal(a, b)
  if fs.size(a) ~= fs.size(b) then return false end
  local first <close>, err = fs.open(a, "rb")
  if not first then return nil, err end
  local second <close>, reason = fs.open(b, "rb")
  if not second then return nil, reason end
  while true do
    local x, rx = first:read(2048)
    local y, ry = second:read(2048)
    if rx or ry then return nil, rx or ry end
    if x ~= y then return false end
    if not x or x == "" then return true end
  end
end

local function skip(path, options)
  if not options.skip then return false end
  if options.skip[path] then return true end
  for _, pattern in ipairs(options.skip) do
    if path:match(pattern) then return true end
  end
  return false
end

local function copy(from, to, target, replace)
  -- Keep an existing file intact if a cross-volume copy fails midway.
  local dest = to
  if replace then
    repeat
      dest = fs.concat(fs.path(to), ".copy-" .. math.random(1, 0x7fffffff))
    until not fs.exists(dest)
  end
  local ok, err
  if target then ok, err = fs.link(target, dest) else ok, err = fs.copy(from, dest) end
  if ok and replace then ok, err = fs.rename(dest, to) end
  if not ok and fs.exists(dest) and not fs.isDirectory(dest) then fs.remove(dest) end
  return ok, err
end

local function visit(from, to, opts, mounts, ancestors)
  local move = opts.cmd == "mv"
  if skip(from, opts) then return true, nil, true end
  if mounts[from] then
    if move then return nil, "cannot move a mount point" end
    if opts.x and #ancestors > 0 then return true, nil, true end
  end
  if not fs.exists(from) then return nil, "no such file or directory" end
  local linked, target = fs.isLink(from)
  if not (linked and (move or opts.P or opts.r)) then target = nil end
  local directory = not target and fs.isDirectory(from)
  local exists = fs.exists(to)
  local sameVolume = fs.get(from) == fs.get(to)
  if exists and fs._sameFile(from, to) then return nil, "source and destination are the same file" end
  if directory then
    if not (opts.r or move) then return nil, "omitting directory" end
    if fs._contains(from, to) then return nil, "cannot transfer a directory into itself" end
    for _, previous in ipairs(ancestors) do
      if fs._contains(from, previous) then return nil, "directory cycle" end
    end
    if exists and (fs.isLink(to) or not fs.isDirectory(to)) then return nil, "destination is not a directory" end
    if move and exists then
      local entries, err = fs._entries(to)
      if not entries then return nil, err end
      if entries() then return nil, "destination directory not empty" end
    end
  elseif exists then
    if fs.isDirectory(to) then return nil, "cannot overwrite a directory" end
    if opts.i and not opts.f then
      io.write("overwrite '", to, "'? [Y/n] ")
      local reply = io.read()
      if not reply or reply ~= "" and not reply:match("^[Yy]") then return true, nil, true end
    elseif opts.n then return true, nil, true end
    if opts.u and not target then
      local same, err = equal(from, to)
      if err then return nil, err end
      if same then return true, nil, true end
    end
  end

  if opts.v then io.write(from, " -> ", to, "\n") end
  if move and sameVolume and (not directory or not exists and not next(opts.skip or {})) then
    return fs.rename(from, to)
  end
  if not directory then
    local ok, err = copy(from, to, target, exists)
    if not ok then return nil, err end
    if move then return fs.remove(from) end
    return true
  end
  local entries, err = fs._entries(from)
  if not entries then return nil, err end
  if not exists then
    local created, reason = fs.makeDirectory(to)
    if not created then return nil, reason end
  end
  local retained = false
  ancestors[#ancestors + 1] = from
  for name in entries do
    name = name:gsub("/$", "")
    if name == "" or name == "." or name == ".." or name:find("[/\\]") then return nil, "invalid directory entry" end
    local ok, reason, skipped = visit(fs.concat(from, name), fs.concat(to, name), opts, mounts, ancestors)
    if not ok then return nil, name .. ": " .. tostring(reason) end
    retained = retained or skipped
  end
  ancestors[#ancestors] = nil
  -- Never recursively delete a tree after copying it. A skipped file or a
  -- file created during the copy must stay on the original volume.
  if move and not retained then return fs._removeEmpty(from) end
  return true, nil, retained
end

function transfer.recurse(from, to, options, mounts)
  if not mounts then
    mounts = {}
    for proxy, path in fs.mounts() do mounts[path] = proxy end
  end
  return visit(shell.resolve(from), shell.resolve(to), options, mounts, {})
end

function transfer.batch(args, options)
  options.exit_code = 0
  local function fail(name, reason)
    io.stderr:write(options.cmd or "cp", ": ", name, ": ", tostring(reason), "\n")
    options.exit_code = 1
  end
  local dest = args[#args]
  if not dest or dest == "" or #args < 2 then
    fail(dest or "", "missing operand")
    return 1
  end
  local path = shell.resolve(dest)
  local folder = fs.isDirectory(path)
  if not folder and (#args > 2 or dest:sub(-1) == "/") then
    fail(dest, "not a directory")
    return 1
  end
  for i = 1, #args - 1 do
    local name = args[i]
    local from = shell.resolve(name)
    local contents = ("/" .. name):match("/%.%.?/*$")
    if name == "" or contents and options.cmd == "mv" then
      fail(name, "invalid source")
    elseif (contents or name:sub(-1) == "/") and not fs.isDirectory(from) then
      fail(name, "not a directory")
    else
      local to = folder and not contents and fs.concat(path, fs.name(from) or "") or path
      local ok, reason = transfer.recurse(from, to, options)
      if not ok then fail(name, reason) end
    end
  end
  return options.exit_code
end

return transfer
