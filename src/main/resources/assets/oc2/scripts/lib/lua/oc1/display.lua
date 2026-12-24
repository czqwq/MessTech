-- SPDX-License-Identifier: MIT
-- Screen readback and off-screen pages live in the guest. The serial terminal
-- has no readback command, so only writes through this GPU can be retrieved.
local unicode = require("oc1.unicode")
local reclaim = require("oc1.memory")
local display = {gpu = {}, screen = {}}
local gpu, screen = display.gpu, display.screen
local WIDTH, HEIGHT = 80, 24
local VRAM = WIDTH * HEIGHT * 2
local FLAG = 0x1000000
local active, pages, used, on = 0, {}, 0, true
local blank = string.pack("<I4I4", 0xffffff, 0)
local terminal

function display.send(s)
  if console and console.write then return console.write(s) end
  if not terminal then
    local ok, native = pcall(require, "term")
    terminal = ok and native or io
  end
  terminal.write(s)
  if terminal == io then io.flush() end
end

local function int(n)
  return math.tointeger(n) or math.floor(n)
end

local function palette(depth)
  if depth == 4 then
    return {
      [0]=0xffffff,0xffcc33,0xcc66cc,0x6699ff,0xffff33,0x33cc33,0xff6699,0x333333,
      0xcccccc,0x336699,0x9933cc,0x333399,0x663300,0x336600,0xff3333,0x000000
    }
  end
  local colors = {}
  for i = 0, 15 do colors[i] = 0x0f0f0f * (i + 1) end
  return colors
end

local function buffer(w, h)
  return {
    w=w, h=h, vw=w, vh=h, depth=8, fg=0xffffff, bg=0,
    palette=palette(8), blocks={}, default=blank
  }
end
pages[0] = buffer(WIDTH, HEIGHT)

-- A single sparse 80x24 table can require a large contiguous allocation when
-- it is rehashed, even with ample free memory in a 2 MiB OpenOS II guest.
-- Limit each allocation to a terminal row. Off-screen pages can have arbitrary
-- dimensions, so split their linear cell indices into the same sized blocks.
local function read(p, i)
  local block = p.blocks[(i - 1) // WIDTH + 1]
  if not block then return nil, p.default end
  local col = (i - 1) % WIDTH + 1
  return block[col], block.styles[col] or p.default
end

local function write(p, i, ch, style)
  local k, col = (i - 1) // WIDTH + 1, (i - 1) % WIDTH + 1
  local block = p.blocks[k]
  if style == p.default then style = nil end
  if not block then
    if not ch and not style then return end
    block = {styles={}}
    p.blocks[k] = block
  end
  block[col], block.styles[col] = ch, style
end

local function eraseGlyph(p, i)
  local block = p.blocks[(i - 1) // WIDTH + 1]
  if block then block[(i - 1) % WIDTH + 1] = nil end
end

local function paletteIndex(value)
  if value >= FLAG then return value - FLAG end
end

local function actual(p, value)
  local index = paletteIndex(value)
  if index then return p.palette[index], index end
  return value, nil
end

local function checkIndex(n)
  n = int(n)
  assert(n >= 0 and n < 16, "invalid palette index")
  return n
end

local function checkRGB(n)
  n = int(n)
  assert(n >= 0 and n < FLAG, "invalid RGB color")
  return n
end

-- OC1 PackedColor uses a 6 x 8 x 5 cube plus the 16 editable colors at
-- depth 8, and just the 16 palette entries at depth 4.
local function quantize(p, n)
  if n >= FLAG then return n end
  if p.depth == 1 then return n == 0 and 0 or 0xffffff end
  local r, g, b = n >> 16, (n >> 8) & 255, n & 255
  local function delta(color)
    local dr = r - (color >> 16)
    local dg = g - ((color >> 8) & 255)
    local db = b - (color & 255)
    return 2126 * dr * dr + 7152 * dg * dg + 722 * db * db
  end
  local best, distance = 0, math.huge
  for i = 0, 15 do
    local d = delta(p.palette[i])
    if d < distance then best, distance = FLAG+i, d end
    if distance == 0 then return best end
  end
  if p.depth == 8 then
    local function channel(v, steps)
      return (((v * steps + 127) // 255) * 255 + steps // 2) // steps
    end
    local cube = (channel(r, 5) << 16) | (channel(g, 7) << 8) | channel(b, 4)
    if delta(cube) < distance then return cube end
  end
  return best
end

local function styleOf(p)
  if not p.style then
    p.style = string.pack("<I4I4", quantize(p, p.fg), quantize(p, p.bg))
  end
  return p.style
end

local function sgr(p, style)
  local fg, bg = string.unpack("<I4I4", style)
  fg, bg = actual(p, fg), actual(p, bg)
  return string.format("\27[38;2;%d;%d;%d;48;2;%d;%d;%dm",
    fg >> 16, (fg >> 8) & 255, fg & 255, bg >> 16, (bg >> 8) & 255, bg & 255)
end

-- Map box drawing to the DEC graphics plane in OC2's terminal font. Every
-- emitted cell occupies one native column, even for an unsupported glyph.
local dec = {
  ["┘"]="j", ["┐"]="k", ["┌"]="l", ["└"]="m", ["┼"]="n", ["─"]="q",
  ["├"]="t", ["┤"]="u", ["┴"]="v", ["┬"]="w", ["│"]="x", ["▒"]="a",
  ["◆"]=string.char(96), ["≤"]="y", ["≥"]="z", ["π"]="{", ["≠"]="|"
}
local function glyph(ch)
  if not ch or ch == "" then return " " end
  local code = ch:byte()
  if code < 32 or code == 127 then return " " end
  if code < 128 then return ch end
  if dec[ch] then return "\27(0" .. dec[ch] .. "\27(B" end
  local cp = utf8.codepoint(ch)
  if cp < 160 then return " " end
  return cp <= 0xffff and ch or "?"
end

-- Flush at most one row at a time. Avoid page-sized temporary tables and
-- restore both cursor and SGR, so arbitrary GPU writes do not move the tty.
local function render(p, x1, y1, x2, y2)
  if p ~= pages[0] or not on then return end
  x1, y1 = math.max(1, x1), math.max(1, y1)
  x2, y2 = math.min(p.vw, x2), math.min(p.vh, y2)
  if x1 > x2 or y1 > y2 then return end
  for y = y1, y2 do
    local row = {string.format("\0277\27[%d;%dH", y, x1)}
    local last
    local base = (y - 1) * p.w
    for i = base + x1, base + x2 do
      local ch, style = read(p, i)
      if style ~= last then
        row[#row+1] = sgr(p, style)
        last = style
      end
      row[#row+1] = glyph(ch)
    end
    row[#row+1] = "\0278"
    display.send(table.concat(row))
  end
end

local function redraw(p)
  if p ~= pages[0] or not on then return end
  display.send("\0277\27[0m\27[2J\0278")
  render(p, 1, 1, p.vw, p.vh)
end

local function resized(p)
  if p ~= pages[0] then return end
  redraw(p)
  local computer = package.loaded["oc1.computer"]
  if computer then
    local screenId = require("component").screen.address
    computer.pushSignal("screen_resized", screenId, p.vw, p.vh)
  end
end

function display.reset()
  pages[0] = buffer(WIDTH, HEIGHT)
  active = 0
  resized(pages[0])
end

function screen.isOn() return on end

function screen.turnOn()
  local changed = not on
  on = true
  if changed then redraw(pages[0]) end
  return changed, on
end

function screen.turnOff()
  local changed = on
  on = false
  if changed then display.send("\0277\27[0m\27[2J\0278") end
  return changed, on
end

function gpu.buffers()
  local handles = {}
  for id in pairs(pages) do if id > 0 then handles[#handles+1] = id end end
  table.sort(handles)
  return handles
end

function gpu.getActiveBuffer() return active end

function gpu.setActiveBuffer(id)
  if not pages[id] then return nil, "invalid buffer index" end
  local old = active
  active = id
  return old
end

function gpu.allocateBuffer(w, h)
  w, h = int(w or WIDTH), int(h or HEIGHT)
  if w < 1 or h < 1 then return nil, "invalid page dimensions" end
  if w > (VRAM - used) // h then return nil, "not enough video memory" end
  local id = 1
  while pages[id] do id = id + 1 end
  pages[id] = buffer(w, h)
  used = used + w * h
  return id
end

function gpu.freeBuffer(id)
  id = id or active
  local p = pages[id]
  if not p or id == 0 then return nil, "no buffer at index" end
  if active == id then active = 0 end
  used = used - p.w * p.h
  pages[id] = nil
  return true
end

function gpu.freeAllBuffers()
  local n = #gpu.buffers()
  active, pages, used = 0, {[0]=pages[0]}, 0
  return n
end

function gpu.freeMemory() return VRAM - used end
function gpu.totalMemory() return VRAM end
function gpu.getBufferSize(id)
  local p = pages[id or active]
  if not p then return nil, "invalid buffer index" end
  return p.w, p.h
end

function gpu.getResolution() return gpu.getBufferSize() end
function gpu.maxResolution() return WIDTH, HEIGHT end

local function dimensions(w, h, mw, mh)
  w, h = int(w), int(h)
  assert(w > 0 and h > 0 and w <= mw and h <= mh, "unsupported resolution")
  return w, h
end

function gpu.setResolution(w, h)
  local p = pages[active]
  w, h = dimensions(w, h, WIDTH, HEIGHT)
  if w == p.w and h == p.h then return false end
  if active > 0 then
    local nextUsed = used - p.w * p.h + w * h
    if nextUsed > VRAM then return nil, "not enough video memory" end
    used = nextUsed
  end
  local nextPage = {blocks={}, default=p.default}
  for y = 0, math.min(h, p.h) - 1 do
    for x = 1, math.min(w, p.w) do
      local old, new = y * p.w + x, y * w + x
      write(nextPage, new, read(p, old))
    end
    if w < p.w and read(p, y * p.w + w + 1) == "" then eraseGlyph(nextPage, (y+1) * w) end
  end
  p.w, p.h, p.vw, p.vh, p.blocks = w, h, w, h, nextPage.blocks
  resized(p)
  return true
end

function gpu.getViewport()
  local p = pages[active]
  return p.vw, p.vh
end

function gpu.setViewport(w, h)
  local p = pages[active]
  w, h = dimensions(w, h, p.w, p.h)
  if w == p.vw and h == p.vh then return false end
  p.vw, p.vh = w, h
  resized(p)
  return true
end

function gpu.getDepth() return pages[active].depth end
function gpu.maxDepth() return 8 end

function gpu.setDepth(depth)
  assert(depth == 1 or depth == 4 or depth == 8, "unsupported color depth")
  local p = pages[active]
  local old = p.depth
  if depth ~= old then
    local previous = {palette=p.palette}
    p.fg, p.bg = actual(p, p.fg), actual(p, p.bg)
    p.depth, p.palette, p.style = depth, palette(depth), nil
    local converted = {}
    local function convert(style)
      if converted[style] then return converted[style] end
      local fg, bg = string.unpack("<I4I4", style)
      local updated = string.pack("<I4I4", quantize(p, actual(previous, fg)), quantize(p, actual(previous, bg)))
      converted[style] = updated
      return updated
    end
    p.default = convert(p.default)
    for _, block in pairs(p.blocks) do
      converted = {}
      for i, style in pairs(block.styles) do block.styles[i] = convert(style) end
    end
    render(p, 1, 1, p.vw, p.vh)
  end
  return old
end

function gpu.getPaletteColor(index) return pages[active].palette[checkIndex(index)] end
function gpu.setPaletteColor(index, value)
  local p = pages[active]
  index, value = checkIndex(index), checkRGB(value)
  local old = p.palette[index]
  assert(p.depth > 1, "color palette not supported")
  p.palette[index], p.style = value, nil
  if old ~= value then render(p, 1, 1, p.vw, p.vh) end
  return old
end

local function getColor(key)
  local value = pages[active][key]
  return value & 0xffffff, value >= FLAG
end

local function setColor(key, value, indexed)
  local p = pages[active]
  local old = p[key]
  assert(not indexed or p.depth > 1, "color palette not supported")
  p[key] = indexed and FLAG + checkIndex(value) or checkRGB(value)
  if p[key] ~= old then p.style = nil end
  return actual(p, old)
end

function gpu.setBackground(value, palette) return setColor("bg", value, palette) end
function gpu.setForeground(value, palette) return setColor("fg", value, palette) end
function gpu.getBackground() return getColor("bg") end
function gpu.getForeground() return getColor("fg") end

function gpu.get(x, y)
  local p = pages[active]
  x, y = int(x), int(y)
  assert(x >= 1 and x <= p.w and y >= 1 and y <= p.h, "index out of bounds")
  local i = (y - 1) * p.w + x
  local ch, style = read(p, i)
  local fg, bg = string.unpack("<I4I4", style)
  local foreground, fi = actual(p, fg)
  local background, bi = actual(p, bg)
  return (ch and ch ~= "") and ch or " ", foreground, background, fi, bi
end

-- "" is the second column of a wide codepoint. Clear the other half when
-- overwriting just one column. Do not disturb cells outside the current row.
local function put(p, x, y, ch, wide, style)
  if x < 1 or x > p.w or y < 1 or y > p.h then return x, x end
  local left, right = x, x
  local i = (y - 1) * p.w + x
  if x > 1 and read(p, i) == "" then
    eraseGlyph(p, i-1)
    left = x-1
  end
  if x < p.w and read(p, i+1) == "" then
    eraseGlyph(p, i+1)
    right = x+1
  end
  if wide and x < p.w then
    right = x + 1
    if x + 1 < p.w and read(p, i+2) == "" then
      eraseGlyph(p, i+2)
      right = x+2
    end
    write(p, i+1, "", style)
  end
  write(p, i, wide and x == p.w and " " or ch, style)
  return left, right
end

function gpu.set(x, y, value, vertical)
  local p = pages[active]
  x, y = int(x), int(y)
  local left, top = x, y
  local style = styleOf(p)
  local right = x - 1
  for _, cp in utf8.codes(value) do
    if x > p.w or y > p.h then break end
    local ch = utf8.char(cp)
    local wide = cp >= 128 and unicode.isWide(ch)
    local l, r = put(p, x, y, ch, wide, style)
    left, right = math.min(left, l), math.max(right, r)
    if vertical then y = y + 1 else x = x + (wide and 2 or 1) end
  end
  if right >= left then render(p, left, top, right, vertical and y-1 or y) end
  return true
end

function gpu.fill(x, y, w, h, ch)
  assert(utf8.len(ch) == 1, "invalid fill character")
  local p = pages[active]
  x, y, w, h = int(x), int(y), int(w), int(h)
  local x1, x2 = math.max(x, 1), math.min(x + w - 1, p.w)
  local y1, y2 = math.max(y, 1), math.min(y + h - 1, p.h)
  if x1 > x2 or y1 > y2 then return true end
  local style = styleOf(p)
  local left, right = x1, x2
  if x1 == 1 and y1 == 1 and x2 == p.w and y2 == p.h and ch == " " then
    p.default, p.blocks = style, {}
    if p == pages[0] and on and p.vw == WIDTH and p.vh == HEIGHT then
      display.send("\0277" .. sgr(p, style) .. "\27[2J\0278")
      return true
    end
  else
    local wide = unicode.isWide(ch)
    for row = y1, y2 do
      for col = x1, x2, wide and 2 or 1 do
        local l, r = put(p, col, row, ch, wide, style)
        left, right = math.min(left, l), math.max(right, r)
      end
    end
  end
  render(p, left, y1, right, y2)
  return true
end

-- Copy in the direction that preserves unread source cells, including when
-- a row crosses a storage block or the two pages use different defaults.
local function blit(dst, x, y, w, h, src, sx, sy)
  local left, top = math.max(0, 1 - x, 1 - sx), math.max(0, 1 - y, 1 - sy)
  local right, bottom = math.min(w-1, dst.w-x, src.w-sx), math.min(h-1, dst.h-y, src.h-sy)
  if right < left or bottom < top then return true end
  local down = src == dst and sy < y
  local reverse = src == dst and sy == y and sx < x
  local x1, x2 = x+left, x+right
  for row = down and bottom or top, down and top or bottom, down and -1 or 1 do
    local from = (sy+row-1) * src.w + sx
    local to = (y+row-1) * dst.w + x
    local l, r = to + left, to + right
    local clipped = sx + right < src.w and read(src, from+right+1) == ""
    for col = reverse and right or left, reverse and left or right, reverse and -1 or 1 do
      write(dst, to + col, read(src, from + col))
    end
    if read(dst, l) == "" then eraseGlyph(dst, l) end
    local before = x + left > 1 and read(dst, l-1)
    if before and unicode.isWide(before) then
      eraseGlyph(dst, l-1)
      x1 = x+left-1
    end
    if x + right < dst.w and read(dst, r+1) == "" then
      eraseGlyph(dst, r+1)
      x2 = x+right+1
    end
    if clipped then eraseGlyph(dst, r) end
  end
  render(dst, x1, y+top, x2, y+bottom)
  return true
end

function gpu.copy(x, y, w, h, tx, ty)
  local p = pages[active]
  x, y = int(x), int(y)
  return blit(p, x + int(tx), y + int(ty), int(w), int(h), p, x, y)
end

function gpu.bitblt(id, x, y, w, h, from, sx, sy)
  local dst, src = pages[id or 0], pages[from or active]
  if not dst or not src then return nil, "invalid buffer index" end
  return blit(dst, int(x or 1), int(y or 1), int(w or dst.w), int(h or dst.h),
    src, int(sx or 1), int(sy or 1))
end

-- Scroll the whole serial terminal without retransmitting 23 rows per line.
-- Leave earlier OpenOS II output intact even if it is not in the OC1 cache.
function display.scroll(lines)
  local p = pages[0]
  if active ~= 0 or p.vw ~= WIDTH or p.vh ~= HEIGHT or math.abs(lines) >= HEIGHT then return false end
  reclaim()
  local count = math.abs(lines)
  local from = lines > 0 and count + 1 or 1
  local dest = lines > 0 and 1 or count + 1
  local gap = lines > 0 and HEIGHT - count + 1 or 1
  table.move(p.blocks, from, from + HEIGHT - count - 1, dest)
  local style = styleOf(p)
  for row = gap, gap + count - 1 do
    p.blocks[row] = nil
    if style ~= p.default then
      for i = (row-1)*WIDTH + 1, row*WIDTH do write(p, i, nil, style) end
    end
  end
  if on then
    local command = lines > 0 and "S" or "T"
    display.send("\0277" .. sgr(p, style) .. "\27[" .. math.abs(lines) .. command .. "\0278")
  end
  return true
end

return display
