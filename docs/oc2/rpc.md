# OC2 高层设备接口

RISC-V 客体通过三个 VirtIO 串口访问设备。OpenOS II 和安装了 OC2 脚本的 Linux 可以使用 `devices`。Z80 使用独立的 MLAPI。Forge 1.7.10 的适配代码位于 `src/main/java/li/cil/oc2/rpc/`。

```lua
local devices = require("devices")
local system = assert(devices:find("system"))
print(system:address(), system:energy(), system:maxEnergy())
local item = system:getItemId("minecraft:redstone")
print(item, system:getItemName(item))
for _, device in ipairs(devices:list()) do
  print(device.deviceId, table.concat(device.typeNames, ", "))
end
```

## 主机和注册表

`SystemDevice.create(host)` 注册 `system`。其 `address()` 返回机器 UUID，和单个外设的设备 ID 含义不同。`isRobot()`、`isRunning()`、`instructions()` 返回主机类型、运行状态、已执行指令计数。`energy()`、`maxEnergy()` 读取当前储能与容量，`totalMemory()` 返回已安装内存字节数。`getCursor()` 返回从 1 起算的终端列、行数组。

| HLAPI 名称 | SYSTEM 的 MLAPI 方法码 | 作用 |
|---|---|---|
| `getItemName(id)` / `getItemId(name)` | 1 / 2 | 物品 |
| `getFluidName(id)` / `getFluidId(name)` | 3 / 4 | 流体 |
| `getBlockName(id)` / `getBlockId(name)` | 5 / 6 | 方块 |

SYSTEM 位于 MLAPI 索引 0，数字 ID 为小端无符号 16 位。ID 取自当前存档的注册表，跨存档应保存名称。物品与方块省略命名空间时按 `minecraft` 解析。流体接受 Forge 的短名称或匹配的完整名称。水和岩浆使用 `minecraft:water` 与 `minecraft:lava`。未知名称、缺失 ID 和超出协议范围的 ID 均报错。

## 增加外设

在设备扫描构造 `MachineHost.rpcDevices()` 列表时加入 `RpcDevice`，使用持久 UUID 或稳定字符串。相同 UUID 的能力合并显示，`device.withAlias(name)` 为本次扫描增加别名并保留原对象的事件连接。

```java
public final class Sensor {
    @RpcMethod(parameters = { "side" })
    public String facing(RpcContext context, RpcSide side) {
        return side.toGlobal(context.host().facing()).name();
    }
}

// 在外设提供方中注册，tile 为实际设备，out 为本次扫描结果。
out.add(new RpcDevice(tile.deviceId(), "sensor", new Sensor()));
```

内置设备通过 `@RpcMethod` 暴露 public 实例方法。第三方设备可使用公开的 `@Callback` 或显式实现 `RPCDevice`，详见[附属模组接口](api.md)。注解支持覆盖方法名、参数名、说明、返回说明及固定 `energy` 费用。方法可重载，首参数可选用自动注入的 `RpcContext`。可变能耗用 `context.consumeEnergy(amount)`，同一费用避免重复扣除。回调在服务器主线程执行，需检查世界权限、区块是否已加载和设备是否仍有效，避免阻塞操作。`IllegalArgumentException` 和 `IllegalStateException` 的消息会交给客体，勿写入宿主路径等敏感信息。

支持布尔值、数值、字符串、UUID、枚举、数组、列表、字符串键映射和 Gson JSON 元素。`RpcSide` 和公开的 `api.util.Side` 接受方向名、首字母以及数字 0 至 5，对应下、上、后、前、左、右。东西南北为绝对朝向。`RobotOperationSide` 接受前、上、下及对应的数字 0 至 2。`ForgeDirection` 使用绝对方向和 Forge 序号。

返回 `ItemStack` 和 `FluidStack` 时通过 `WorldDevices.item` 和 `WorldDevices.fluid` 生成筛选后的字段，保留数量、名称等常用信息。原始 NBT 不作为 RPC 值公开。自定义值可通过 `API.registerRPCTypeAdapter("example:reading", new RPCTypeAdapter(Reading.class, adapter))` 注册精确类型。输入方向需要 Gson `JsonDeserializer`，输出方向需要 `JsonSerializer`，也可使用双向 `TypeAdapter`。不允许覆盖内置类型。使用 `RPCInvocation.getGson()` 时应由附属模组固定目标类型，二进制引用仅在当前调用内有效。

事件通过 `device.sendEvent(type, data)` 发送。需要区分多台主机时实现 `RpcEventSource`，在 `mountRpc` 和 `unmountRpc` 维护连接，再调用 `context.sendEvent`。事件不携带二进制，设备可另设读取方法。原生 OpenComputers 联动见 [opencomputers.md](opencomputers.md)。

## 传输与边界

* `GuestBoard` 创建 `oc2.rpc.0`、`oc2.blob.0` 和 `oc2.event.0`。`RpcBus` 处理 `list`、`methods`、`invoke`，回复回显请求 `id` 及设备表版本 `gen`。枚举和方法说明来自快照。一次最多有一个调用等待主线程，执行前重新按设备 ID 查询。
* `RpcCodec` 使用 NUL 分隔的 UTF-8 JSON，请求上限 4 KiB，回复上限 256 KiB。二进制总计上限 512 KiB。Lua 传入字节串时用 `devices:blob(bytes)`。二进制端口在请求前写入，JSON 的 `blobs` 提供每段长度和 CRC32，参数里的 `$blob` 从 0 开始引用。
* `RpcChannels` 的事件队列上限为 8 KiB，另为溢出通知预留空间。收到 `devicesChanged` 或 `eventsDropped` 时应刷新缓存。Ceres 保存未完成的请求、回复、二进制和事件进度。服务器停机后能否恢复运行还取决于整机快照是否有效。
* `src/test/java/li/cil/oc2/rpc/RpcBusTest.java` 使用内存串口验证协议、挂载和存档边界。该测试不涵盖真实客体启动和游戏内联动。
