#!/usr/bin/lua

local devices = require("devices")
local time = require("posix.time")

local device = devices:find("file_import_export")

if not device then
    io.stderr:write("A File Import/Export Card is required for this functionality.\n")
    os.exit(1)
end

device:reset()

if not device:requestImportFile() then
    io.stderr:write("No users present to request file from.\n")
    os.exit(1)
end

-- OpenOS II has its own fs API. The Linux image provides the same operations through luaposix.
local kernel = rawget(_G, "fs")
local stat = kernel or require("posix.sys.stat")
local link = kernel and kernel.link or require("posix.unistd").link

local function regular(entry)
    if kernel then return entry.kind == "file" end
    local result = stat.S_ISREG(entry.st_mode)
    return result and result ~= 0
end

local function destination(name)
    while name and name ~= "" do
        local existing = stat.lstat(name)
        if not existing then return name end
        io.write("File '" .. name .. "' exists. ")
        if regular(existing) then io.write("[O]verwrite/") end
        io.write("[U]se another name/[C]ancel? ")
        io.flush()
        local choice = (io.read() or ""):lower()
        if choice == "" or choice == "c" then return end
        if choice == "o" and regular(existing) then return name, existing end
        if choice == "u" then
            io.write("Enter new name: ")
            io.flush()
            name = io.read()
        end
    end
end

local directory, temporary, file
local function receive()
    local info = device:beginImportFile()
    while not info do
        time.nanosleep({tv_sec=0,tv_nsec=100000000})
        info = device:beginImportFile()
    end
    local name, replaced = destination(arg[1] or info.name or "imported")
    if not name then device:reset() return end
    io.write("Importing " .. name)
    io.flush()

    -- Reserve a private staging directory on the destination volume. OpenOS II has no "wx" mode.
    -- Never truncate a previously confirmed file until the card and the disk both finish.
    local parent = name:match("^(.*/)") or ""
    local candidate = parent .. ".oc2-import-" .. math.random(0x7fffffff)
    if kernel then assert(kernel.mkdir(candidate)) else assert(stat.mkdir(candidate, 448)) end
    directory = candidate
    temporary = directory .. "/data"
    file = assert(io.open(temporary, "wb"))

    local received, percent = 0, 0
    while true do
        local bytes = device:readImportFile()
        if not bytes then break end
        assert(#bytes > 0 and received + #bytes <= info.size, "invalid file length")
        assert(file:write(bytes))
        received = received + #bytes
        local progress = math.floor(100 * received / info.size)
        if progress < 100 and progress >= percent + 5 then
            io.write("\n" .. progress .. "% ")
            percent = progress
        elseif progress < 100 then
            io.write(".")
        end
        io.flush()
    end
    assert(file:close())
    file = nil
    assert(received == info.size, "incomplete transfer")
    if replaced then
        local current = stat.lstat(name)
        assert(current and regular(current) and current.size == replaced.size and current.mtime == replaced.mtime
            and current.st_ino == replaced.st_ino and current.st_mtime == replaced.st_mtime
            and current.st_size == replaced.st_size, "destination changed while importing")
        assert(os.rename(temporary, name))
        temporary = nil
    else
        -- A competing process may have created the chosen name while we were receiving.
        assert(link(temporary, name))
    end
    io.write("\n100%\n")
end

local ok, err = pcall(receive)
if file then pcall(file.close, file) end
if temporary then os.remove(temporary) end
if directory then os.remove(directory) end
if not ok then
    pcall(device.reset, device)
    err = tostring(err)
    if err:match("import was canceled$") then err = "Import was canceled by the user." end
    io.stderr:write("\n" .. err .. "\n")
    os.exit(1)
end
