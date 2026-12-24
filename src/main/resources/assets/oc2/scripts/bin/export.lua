#!/usr/bin/lua

local devices = require("devices")
local device = devices:find("file_import_export")

if not device then
    io.stderr:write("A File Import/Export Card is required for this functionality.\n")
    os.exit(1)
end

if #arg == 0 then
    io.write("Usage: export.lua filename\n")
    os.exit(1)
end

local file = assert(io.open(arg[1], "rb"))
local function send()
    device:reset()
    device:beginExportFile(arg[1])
    io.write("Exporting ")
    io.flush()
    while true do
        local str, reason = file:read(16 * 1024)
        if not str then
            if reason then error(reason, 0) end
            break
        end
        if #str > 0 then
            device:writeExportFile(devices:blob(str))
            io.write(".")
            io.flush()
        end
    end
    assert(file:close())
    file = nil
    device:finishExportFile()
end

local ok, err = pcall(send)
if file then pcall(file.close, file) end
io.write("\n")
if not ok then
    pcall(device.reset, device)
    io.stderr:write(tostring(err) .. "\n")
    os.exit(1)
end
