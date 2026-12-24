-- SPDX-License-Identifier: MIT
-- OC1's public shell functions. OpenOS II still parses command lines and pipes.
local shell = require("oc1.shell")
local env = require("oc1.os")
local fs = require("oc1.filesystem")
local unicode = require("oc1.unicode")
local sh = {internal = {}}

function sh.getLastExitCode()
  return require("oc1.computer")._state().exitCode or 0
end

function sh.internal.command_result_as_code(value)
  if value == true or value == nil then return 0 end
  if value == false then return 1 end
  return type(value) == "number" and value or 2
end

function sh.internal.command_passed(value)
  return sh.internal.command_result_as_code(value) == 0
end

function sh.expand(input)
  local function value(name)
    if name == "?" then return tostring(sh.getLastExitCode()) end
    return env.getenv(name) or ""
  end
  return (input:gsub("%$([_%w%?]+)", value):gsub("%${([_%w%?]+)}", value))
end

function sh.execute(environment, command, ...)
  if command:match("^%s*#") then return true, 0 end
  return shell.execute(command, environment, ...)
end

function sh.getMatchingPrograms(prefix)
  local names, seen = {}, {}
  if not prefix or prefix == "" then return names end
  local function add(name)
    if not seen[name] and name:sub(1, #prefix) == prefix then
      names[#names + 1], seen[name] = name, true
    end
  end
  for alias in shell.aliases() do add(alias) end
  for dir in shell.getPath():gmatch("[^:]+") do
    for file in fs.list(shell.resolve(dir)) do add(file:gsub("%.lua$", "")) end
  end
  return names
end

local function escape(path)
  return (path:gsub("([%s\\'\"$#;&|<>%*%?%[])", "\\%1"))
end

function sh.getMatchingFiles(path)
  local base = path:match("^.*/") or ""
  local prefix = path:sub(#base + 1)
  local names = {}
  for file in fs.list(shell.resolve(base)) do
    if file:sub(1, #prefix) == prefix then
      names[#names + 1] = base .. file:gsub("/$", "")
    end
  end
  -- Resolve the actual path before escaping spaces for the shell.
  if #names == 1 and fs.isDirectory(shell.resolve(names[1])) then names[1] = names[1] .. "/" end
  for i, name in ipairs(names) do names[i] = escape(name) end
  return names
end

local separators = {[";"] = true, ["&&"] = true, ["||"] = true, ["|"] = true}

function sh.internal.hintHandlerSplit(line)
  if line:sub(-1) == "\\" then return end
  local text = require("oc1.text")
  local words = text.tokenize(line, {show_escapes = true})
  if not words or #words == 0 then return end
  local last = words[#words]
  if separators[last] then return end
  if line:sub(-#last) ~= last then return line, nil, "" end
  local prefix = line:sub(1, #line - #last)
  local parts = text.internal.words(last)
  if not parts then return end
  local value = text.internal.normalize(parts, true)[1]
  if #words == 1 or separators[words[#words - 1]] then return prefix, value end
  return prefix, nil, value
end

function sh.hintHandler(line, cursor)
  -- OC1 supplies a one-based character cursor and expects complete replacement lines.
  local before, after = unicode.sub(line, 1, cursor - 1), unicode.sub(line, cursor)
  local prefix, command, arg = sh.internal.hintHandlerSplit(before)
  if not prefix then return {} end
  local program = command and not command:find("/", 1, true)
  if arg then
    local option = arg:match("^.*=")
    if option then prefix, arg = prefix .. escape(option), arg:sub(#option + 1) end
  end
  local names = program and sh.getMatchingPrograms(command) or sh.getMatchingFiles(command or arg)
  table.sort(names)
  for i, name in ipairs(names) do
    local space = (program or #names == 1) and name:sub(-1) ~= "/" and not after:match("^%s")
    names[i] = prefix .. (program and escape(name) or name) .. (space and " " or "") .. after
  end
  return names
end

return sh
