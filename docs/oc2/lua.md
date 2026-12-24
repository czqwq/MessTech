# OC2 的 OC1 Lua 兼容环境

在 OpenOS II 终端输入 `oc1` 进入交互环境，或用 `oc1 /home/demo.lua arg1 arg2` 执行脚本。脚本可通过 `...` 获取参数。普通 `lua` 也能加载 `component`、`sides`、`colors`、`bit32` 和 `serialization`。依赖 OC1 版 `event`、`thread`、`robot`、`shell`、`term`、`filesystem`、`io` 或 `os` 的程序应使用 `oc1`。

```lua
local component = require("component")
local sides = require("sides")
for address, kind in component.list() do print(address, kind) end
if component.isAvailable("redstone") then
  print(component.redstone.getInput(sides.west))
end
if component.isAvailable("transposer") then
  local t = component.transposer
  print(t.getInventorySize(sides.up))
end
```

## OC 组件和 Computronics

预装 OpenOS II 的电脑默认有 2 MiB 内存。兼容层按 80 格分块保存显存，整屏滚动只移动行引用。OpenOS II 可用内存低于 256 KiB 时，组件扫描、原生 OC 请求和滚屏会尝试提前回收无用的临时表。回收后还处于低内存时，下一次回收前至少留出 32 KiB 的分配间隔。该逻辑不修改 Lua 的全局回收参数，手动停止垃圾回收时也不会启动它。处理大型库存、文件和音频仍需自行分批或增配内存。

启用 `opencomputers.allowOCComponents` 后，可通过 `component.list`、`component.proxy` 和 `component.invoke` 使用桥接器公布的原生 OC 组件。机器人仅接入内部 OC 组件时，可以枚举它们，脚本应先判断是否有 `modem`。热插拔会产生 `component_added` 和 `component_removed` 信号。适配器更换驱动后如果地址和类型未变，可调用 `component.refresh()` 再取一次代理。

```lua
local component = require("component")
for address in component.list("tape_drive", true) do
  local tape = assert(component.proxy(address))
  if tape.isReady() then print(address, tape.getLabel(), tape.getSize()) end
end
if component.isAvailable("modem") then
  local modem = component.modem
  local port = 1234
  local opened, reason = modem.open(port)
  if opened == nil then return print(reason) end
  local event, receiver, sender, _, distance, payload =
    require("event").pull(5, "modem_message", modem.address, nil, port)
  if event then print(sender, distance, payload) end
  if opened then modem.close(port) end
end
```

如果原生设备在枚举后、读取元数据时被拔掉，`component.slot`、`methods`、`fields` 和新建 `proxy` 会返回 `nil, reason`。调用已失效的代理方法仍会抛错。脚本需要容忍拔盘时，可以用 `pcall` 包住实际调用。

内置有线网卡的 `modem.open(port)` 新开端口时返回 `true`，端口已打开时返回 `false`。达到上限后再打开其他端口会返回 `nil, "too many open ports"`，端口号超出 1 至 65535 则报错。上面的示例只关闭脚本自己打开的端口。

调用 `require("computer").getDeviceInfo()` 时，兼容层才向 OC 桥批量查询设备信息。用 `modem.address` 索引内置网卡的记录，`capacity` 表示数据包大小上限，`size` 表示可同时打开的端口数，`width` 表示数据包参数个数上限。三个值均为字符串，计算前请用 `tonumber` 转换。可见的原生 OC 设备还可提供 `vendor`、`product` 等字段。未提供信息的设备保留基本类型与说明。

内置有线网卡的 `getWakeMessage()` 返回唤醒文本与是否允许附加参数。`setWakeMessage("start", true)` 设置唤醒文本并允许附加参数，返回之前的两个值。省略第二个参数会保留原设置，传入 `nil` 文本可清除唤醒消息。关机唤醒无需预先打开端口，但受 `opencomputers.allowOCControl` 和所有者权限检查限制。唤醒文本按 UTF-8 处理。

原生调用保留返回值中的 `nil` 和 `false`，支持二进制字符串、稀疏通道表、负数键和 Computronics 的小数音高键。同一个表内不能同时使用 `1` 和 `"1"` 等编码后重名的键。参数表不能循环引用，也不能占用 `$blob` 和 `$ocValue` 两个传输标记。可调用 `component.dispose(value)` 主动释放 OC 返回的用户数据。

扩展方法 `component.batch(address, calls)` 接收一组 `{method = "方法名", args = table.pack(...)}`。原生 OC 批次中途报错或整个回复超出传输上限时，桥会释放本次未交付的文件描述符和用户数据。已完成的写盘、搬运等操作仍然生效，请先检查目标状态再决定是否重试。成功返回的原生文件描述符仍由脚本调用 `disk.close(handle)` 关闭。

Computronics 雷达和 AE 导出总线等 OC 驱动会调用 `Context.pause`。下一次单独调用组件或 OC 用户数据时，支持 `tryInvoke` 的宿主可用 `{waitTicks = N}` 明确告知回调尚未开始。兼容层按剩余游戏刻等待，再用原参数调用，累计最多等待 100 刻，最多重试 16 次。等待期间保留已排队的 OC1 事件。超过等待预算会报 `OC component busy`。正常返回值包装在 `result` 中，即使驱动自己返回带 `waitTicks` 字段的表，也会原样交给脚本。批量调用、旧接口、通信失败、回调报错和格式异常的回复均不会自动重试。

## 转运器与机器人

转运器和机器人库存控制器优先按物理槽位访问，较旧设备会退回侧面可见槽位。物品槽、数据库槽、流体容器槽和普通储罐查询从 1 开始。`transferFluid` 和 `transferFluidFromTankToContainer` 的可选源储罐编号沿用 OC1 的从 0 开始计数规则。流体转移默认请求 1000 mB，返回是否实际转移及转移量。

OC2 转运器在兼容环境中提供 `getFluidTransferRate()`，单位为 L/s。速率为 0 时，`transferFluid` 返回 `nil, "device has fluid transfer rate of 0"`，不搬运流体。成功后按[转运器速率](world-devices.md#转运器速率)等待，期间到达的事件可供后续读取。

转运器和机器人库存控制器的物品表包含公开的 `lore` 和 `enchantments`。物品描述最多读取 8 行，附魔和附魔书检查前 32 个条目，已注册的附魔返回 `name`、`label`、`level`。若启用 OC 组件联动且原生 OC 启用了 `insertIdsInConverters`，还会返回附魔的数字 `id`。这些字段不包含原始 NBT 或存储标识。OC2 自己的库存设备使用 OC2 的访问规则，原生 OC 的 `allowItemStackInspection` 不能作为关闭这些设备的开关。

`local a = t.getAllStacks(side)` 会立即复制前 64 槽。对于不超过 64 槽的库存，之后转移物品或修改返回的物品表及其中的附魔表都不会改变这份快照。更大的库存按需读取后续页，只保留首页和最近读取的一页。重新访问已释放的页会读到当时的库存。

`a[1]` 读取第一槽，空槽返回 `nil`。`for stack in a do` 遇到空槽会得到空表，仍可继续遍历。`a.reset()` 将迭代位置移回开头。`a.getAll()` 返回从 0 编号的表，空槽也是空表。为控制客体内存占用，超过 512 槽时 `a.getAll()` 返回 `nil` 和原因，此时请逐槽访问或循环遍历。

```lua
local component, sides = require("component"), require("sides")
local t = component.transposer
local capacity, reason = t.getContainerCapacityInSlot(sides.west, 1)
if capacity then
  print(t.getContainerLevelInSlot(sides.west, 1), capacity)
else
  print(reason)
end
local db = component.list("database", true)()
if db then print(t.compareStackToDatabase(sides.west, 1, db, 1, true)) end
```

除了查询容器，还可以用 `transferFluidFromTankToContainer`、`transferFluidFromContainerToTank`、`transferFluidBetweenContainers` 指定转移方向及输出槽。`store` 和机器人库存控制器的 `storeInternal` 会写入可见 OC 数据库指定槽，返回值表示该槽先前是否有内容。受保护的 OC2 物品数据无法写入数据库。

宿主支持 `databaseWaitTicks` 时，转运器和机器人库存控制器的数据库读写、地质分析仪的 `store` 都会先查询 OC 的暂停状态。等待采用与单次原生调用相同的预算。兼容层只会重复查询暂停状态，实际读写仍由服务端检查目标是否可见，并且只发起一次。旧宿主保留直接调用行为。

机器人安装对应模块后可调用库存控制器的 `equip`、`getItemInventorySize`、`dropIntoItemInventory` 和 `suckFromItemInventory`。机器人有一个内部储罐。`robot.durability()` 优先检查工具槽，未装备时回退到选中的货舱槽。`swing`、`place` 和 `use` 可传目标面与潜行参数，暂不支持持续使用时长。机器人只能从邻接面访问方块库存。

## 磁盘与标签

原生 OC 文件系统可在兼容环境中手动挂载。将示例中的地址替换为 `component.list("filesystem", true)` 列出的目标磁盘地址。挂载后可用 `loadfile`、`dofile` 和 `require` 加载其中的脚本。

```lua
local fs = require("filesystem")
assert(fs.mount(assert(fs.proxy("磁盘地址")), "/mnt/oc"))
package.path = "/mnt/oc/lib/?.lua;" .. package.path
dofile("/mnt/oc/demo.lua")
assert(fs.umount("/mnt/oc"))
```

收到原生 OC 文件系统移除信号、重新扫描确认设备消失，或整个 OC 桥从设备总线移除后，兼容层会解除该盘的所有挂载和派生目录绑定。当前工作目录位于该盘时会退回 `/`。旧文件句柄随之失效，重新插盘后可在原路径再次挂载。查询暂时失败时保留上一次成功枚举的地址，实际调用仍由宿主复查。脚本自行推入的 `component_removed` 事件不会卸载磁盘。

通过 `filesystem.open` 打开的原生 OC 文件支持 `file:read(math.huge)`。每次只读取一块，受服务端 `filesystem.maxReadBuffer` 限制，OC 1.12.68 默认每次最多 2048 字节。读取整个文件需要循环直到返回 `nil`，并检查第二个返回值中的错误。`component.proxy`、`component.invoke` 和 `component.batch` 同样支持原生文件系统的 `read(handle, math.huge)`。容量无限的原生文件系统通过 `spaceTotal()` 返回 `math.huge`。其他 OC 调用参数仍拒绝无穷值和 NaN。

`require("devfs")` 提供原版 `label.lua` 所需的 `getDevice`、`getDeviceLabel` 和 `setDeviceLabel`。可通过挂载路径或 `/dev/components/by-type/filesystem/0/device` 等选择器查询代理。选择器还支持 `by-address/<地址>/device` 和 `by-label/<标签>/device`。按类型选择时主组件编号为 0。设备有原生标签功能时由设备读写标签，否则别名仅保留到客体重启。这些路径仅用于 `devfs.getDevice` 查询。

## Shell、子脚本和事件

每次启动 `oc1` 会复制 OpenOS II 的变量和别名。OC1 程序通过 `os.getenv()`、`shell.getAlias` 和 `process.info().data` 访问同一份状态。普通子脚本继承父级的变量表和别名表。子脚本若要独立修改，先调用一次 `shell.prime()`。再次调用会保留已有修改。兼容层可展开指向用户 Lua 脚本的别名，复杂管道、重定向和内建命令由 OpenOS II 处理，使用该 shell 自身的环境。

`shell.execute` 执行的子脚本继承父脚本的标准流。子脚本正常返回、抛错或调用 `os.exit` 时，会刷新并关闭自己通过 `io.open` 和 `filesystem.open` 打开的文件，恢复父脚本的重定向和工作目录。父目录所在的盘若已移除，则回到根目录。

`sh.hintHandler` 按字符位置补全命令、别名和路径，支持中文和带空格的文件名。`io.stdin:readLine()` 可以使用 `tty.window.cursor` 指定的历史和补全回调。Tab 和 Shift+Tab 分别向前和向后切换候选。

`event.pull(0, ...)`、`pullMultiple` 和 `pullFiltered` 可以跳过队列前面的无关事件，返回符合筛选条件的事件。被跳过的事件已经派发给监听器，后续查询不会再次读到它们。

## 兼容范围

- 解释器为 OpenOS II 的 Lua 5.4。兼容层提供常用 Lua 5.2 函数和 OpenOS 用户空间 API。旧版字节码、原生 OC 启动内核、磁盘镜像、完整 devfs 与多用户权限管理不在支持范围内。桥接器过滤 `internet`、`debug` 和 `command_block` 组件。
- 虚拟 GPU 使用 80×24 终端，回读范围限于兼容 GPU 管理的内容。串口输入模拟按键释放，支持分包 UTF-8、括号粘贴和鼠标拖动。部分修饰键组合会在 OpenOS II 终端解码时丢失。
- 线程由客体协作调度，长循环应定期调用 `event.pull` 或 `os.sleep`。子进程共享客体运行环境。

## 验证范围

[Forge 世界联调](port-status.md)使用预装 2 MiB 的电脑实测了原生 OC 组件、Computronics、磁盘热拔、滚屏和存档恢复。下列原版命令检查单独在客体中进行。

2 MiB 的 Sedna 客体启动 OpenOS II 后运行了 OC1 原版 `ps`、`source`、`cp`、`mv`、`tree`、`redstone`、`label.lua` 和 Computronics 原版 `tape.lua`。设备调用使用模拟 Java 设备和实际 RPC 通道，覆盖含零字节的磁带数据、中文标签、多面红石、网卡消息、嵌套用户数据、机器人和转运器槽号转换。后续还检查了原生磁盘的挂载与批量读取、端口上限、按地址查询设备信息和数据库暂停。`GuestBootTest` 中包含对应的桥接检查、按键配对与内部 OC 组件发现检查。这些检查未在 Minecraft 世界中运行。
