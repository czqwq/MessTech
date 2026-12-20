# OC2 与原生 OpenComputers 互联

把原生 OC 线缆接到 OC2 计算机机箱，另一端接一台 OC1 计算机。机箱启动后，OC1 能看到 `oc2_computer`，OC2 的 OpenOS II 可以用 `oc1` 运行 OC1 Lua 脚本。机器人的内部总线没有这个原生节点。未安装 OpenComputers 时，机箱跳过桥接和扳手注册，OC2 自己的外设仍可使用。

原生节点、机箱和 RPC 设备各有标识。用 `component.modem.address` 或 `opencomputers` 设备的 `getAddress()` 取得原生网络地址。OC1 看到的 `oc2_computer` 与这张内置有线网卡共用地址。`computer.address()` 返回 OC2 机器 UUID，不可用作这个网络上的目的地址。

## 两台计算机互发消息

先在 OC2 的 OpenOS II 上保存下列脚本为 `listen.lua`，运行 `oc1 listen.lua`。示例使用本机默认的有线网卡。多台机箱共用网络时，记下打印的地址。

```lua
local component = require("component")
local event = require("event")
local modem = component.modem
print(modem.address)
if not modem.isOpen(123) then assert(modem.open(123)) end
local name, receiver, sender, port, distance, text =
  event.pull(60, "modem_message", modem.address, nil, 123)
if name then
  print(sender, text)
  modem.send(sender, port, "pong")
end
modem.close(123)
```

接着在装有原生有线网卡的 OC1 上运行下列脚本。若网络有多个机箱，将 `component.oc2_computer.address` 换为目标机箱打印的地址字符串。

```lua
local component = require("component")
local event = require("event")
local modem = component.modem
if not modem.isOpen(123) then assert(modem.open(123)) end
local target = component.oc2_computer.address
modem.send(target, 123, "ping")
print(event.pull(30, "modem_message", modem.address, target, 123))
modem.close(123)
```

广播用 `modem.broadcast(123, "hello")`。有线消息的事件顺序为 `modem_message, 本地网卡地址, 发送网卡地址, 端口, 0, 数据…`。目的地和端口都要匹配。其他计算机的邻居专用网卡即使收到了包，也不能借它发出的 `computer.signal` 把消息交给本机。桥接的有线网卡不提供无线强度和唤醒消息设置。

也可以直接调用 OC2 机箱的组件。OC1 无需安装网卡即可运行以下代码。

```lua
local host = require("component").oc2_computer
print(host.isRunning(), host.getEnergy(), host.getMaxEnergy())
print(host.send("hello", 123))
```

在 OC2 上用 `oc1` 执行 `print(require("event").pull(30, "oc2_message"))`，得到事件名、发送计算机的 OC 地址、`"hello"` 和 `123`。该消息不占用调制解调器端口。反向广播可以在 OC2 上调用 `require("devices"):find("opencomputers"):signal({"hello", 123})`，接收方同样监听 `oc2_message`。网络广播对同网可达计算机公开。

## 配置和访问权限

| `config/oc2.cfg` 中的类别与键 | 默认值 | 影响 |
| --- | --- | --- |
| `opencomputers.allowOCComponents` | `true` | OC2 可发现和调用可见的原生组件，挂载 OC 方块驱动并接收其组件信号。关闭后有线网卡仍能收发 OC 数据包，OC1 仍可读取机箱状态并直接发送消息 |
| `opencomputers.allowOCControl` | `false` | 允许有权限的同网计算机调用机箱的 `start`、`shutdown`、`stop`、`reboot` |
| `admin.ownerOnly` | `true` | 限制有主机箱的远程电源控制以及携带玩家身份的输入信号 |
| `opencomputers.allowOCFrames` | `false` | 允许将 OC2 网卡收发的以太网帧封装在 OC 的有线数据包中 |
| `energy.useEnergy` | `true` | 机箱可从 OC 网络取电，换算沿用 OC 的 RF 比例，OC 配置为忽略供电时跳过 |

开启电源控制并保留主人限制时，有主机箱只接受同主人 OC2 桥或用户列表包含机箱主人且允许其交互的原生 OC 计算机。OC1 的空用户列表代表公开访问，不能据此取得有主机箱的电源控制权。若从在线玩家和服务器本地档案缓存均无法得到主人名字，原生调用会被拒绝。拒绝返回 `nil, "access denied"`。`shutdown` 请求客体关机，`stop` 直接断电。读取 `isRunning()`、`lastError()`、以 RF 表示的 `getEnergy()` 和 `getMaxEnergy()` 只要求同网可见。`send` 仅在机箱运行且信号能入队时返回成功。

OC2 调用原生组件时会再次检查网络、可达性、可见性和驱动状态。对设有用户列表的 OC 计算机，还会检查机箱主人能否交互。原生 `debug`、`internet`、`command_block` 以及含这些子驱动的复合转接器无法通过组件接口调用。原生 `computer.checked_signal` 需要同世界的存活玩家通过机箱访问检查，远端键盘无需贴近机箱。桥接实现 OC 的 `Context`，要求具体 `Machine` 实例或专用升级的回调仍取决于原生模组。

## OC2 端的设备接口

OC1 脚本优先使用 [Lua 兼容环境](lua.md) 的 `component.list`、`component.proxy` 和 `component.invoke`。连接原生方块、转接器及其他模组机器的方法见[驱动接线](drivers.md)与[模组联动表](mod-compatibility.md)。下列示例只列出原生桥实际可见的组件。

```lua
local oc = assert(require("devices"):find("opencomputers"))
for address, kind in pairs(oc:list()) do
  print(address, kind, oc:slot(address))
  for name, direct in pairs(oc:methods(address)) do
    print(name, direct, oc:doc(address, name))
  end
end
```

| `opencomputers` 的 [RPC](rpc.md) 方法 | 结果或用途 |
| --- | --- |
| `list([type])`、`slot(address)` | 地址到类型的映射，按完整类型名筛选。外接组件的槽位为 `-1` |
| `methods(address)`、`fields(address)`、`doc(address, method)` | 方法到 `direct` 标记的映射、字段读写权限和原生说明。标记为 `false` 的同步方法也可用 |
| `call(address, method[, args])` | 参数数组可省略。结果是完整的多返回值数组。使用 RPC 的 `null` 和 `blob` 表示空位与二进制，Lua 兼容层负责转换 |
| `batch(address, calls)` | 一次最多 64 条同组件调用，每条含 `method` 和可选的 `args`。失败后停止，已执行的操作仍然生效 |
| `getAddress()`、`open(port)`、`isOpen(port)`、`close([port])` | 端口范围 1 至 65535，不指定端口时全部关闭。`maxOpenPorts()` 沿用原生有线网卡配置 |
| `send(address, port[, data])`、`broadcast(port[, data])`、`signal(data)` | 载荷为字符串、数字、布尔、空值或字节数组组成的参数数组。仍须遵守 OC 的包大小和分段限制 |
| `pullSignal()` | 取队首信号，无消息时返回空数组。RPC 的 `signal` 事件仅通知有消息，实际载荷由此方法取出 |

原生文件系统沿用数字文件描述符并在 OC 侧检查调用节点。其他 OC 用户数据由 `ValueTable` 绑定到当前机箱和签发组件，每次访问时复查组件可见性。Lua 可调用回调、读取字段或通过 `component.dispose(value)` 主动释放。断开组件、卸载机箱或关闭客体会释放相关句柄。每台运行中的机箱最多保留 1024 个这类对象，句柄不写入存档。网络地址随机箱保存，开通的端口仅在恢复运行中或启动中客体时恢复，关机会清空端口和待取信号。

Z80 等客体可使用 MLAPI 设备 `OCBRDG`。方法码 `01` 至 `05` 依次用于地址、开端口、关端口、查询端口及发送字节串。`06` 拉取信号，`07` 和 `08` 按从零开始的序号枚举组件和方法。`09` 调用组件，`0A` 取下一页，`0B` 广播信号，`0C` 调用用户数据，`0D` 释放用户数据。分页结果前四字节是小端剩余字节数，每页最多 252 字节有效数据。读取多页时只续读，避免重复执行可能改写设备的回调。类型编码见 `integration/oc/IOReply.java`。

## 运行限制与排查

- 桥在服务器主线程执行。每 tick 至多 64 次组件调用，其中同步调用至多一次。直接回调的限制与额外调用开销共用预算，预算不足时可占用当 tick 尚未使用的同步名额。组件请求暂停期间调用会返回忙碌。遇到失败应检查设备状态，再决定能否重试。
- 每台机箱的原生信号队列最多容纳 64 条。拓扑变化生成 `component_added` 和 `component_removed`，只改变同网可见性时最多等 20 tick 扫描。也可以调用 `component.refresh()` 后直接查询。信号和数据包转换各有 16 KiB 预算，`maxPacketSize()` 还受原生设置限制。收发分别每 tick 最多 32 个包，发送信号也占用发送额度。
- 启用帧封装后，OC2 网卡用端口 `0x4F43`、标记 `oc2:ethernet` 和二进制帧交换数据。帧范围为 14 至 9018 字节，还受原生 OC 包限制。符合格式的帧交给本机网卡，接收无需事先打开该端口。只在可信网络启用。

## 验证范围

`OCInteropTest` 覆盖 OC 参数转换、GT 能量回调、AE2 合成状态与订阅数据、文件描述符、原生复合转接器过滤、用户数据回收及 MLAPI 分页。独立验证还使用 Forge 加载器和 OC 1.12.68 的真实网络、回调生成器、有线网卡及内存文件系统，检查双向传输、权限、分次读写和保存恢复。移除 OC jar 后另用 Forge 的可选接口转换器验证机箱父类加载、更新和卸载。世界、玩家及 OC2 主机在这些隔离检查中使用替身，未覆盖游戏内布线和实际区块重载。
