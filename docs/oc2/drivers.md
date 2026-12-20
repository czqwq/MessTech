# 从 OC2 访问原生 OpenComputers 方块驱动

## 两种接线

安装 OpenComputers 并启用 `config/oc2.cfg` 的 `opencomputers.allowOCComponents` 后，OC2 计算机可在 OpenOS II 上访问 OC 组件。连接方式取决于目标方块。按模组查找接线、配置项和验证范围可见[联动表](mod-compatibility.md)。

| 目标 | 接线 | 例子 |
| --- | --- | --- |
| 方块已有 OC 网络节点 | 用原生 OC 线缆连接到 OC2 计算机，也可以通过 Ender IO 的 OC 导管或 AE2 的 OC P2P 隧道延伸同一个网络 | Computronics 磁带机、聊天盒、雷达 |
| 方块由 OC 的方块驱动或附属模组的驱动提供组件 | 用 OC2 设备总线连接。在计算机的非正面和目标方块处各装一个朝向该方块的总线接口 | AE2 的 ME 控制器、ME 接口，GT 机器，IC2 储电设备 |
| 原生 OC 网络上已有转接器，或需要转接器中的升级 | 将 OC2 计算机接入该 OC 网络，检查转接器对应的面是否开启 | 转接器上已有的可见组件、数据库升级 |

同一台机器用一种接法即可。额外放置原生转接器或从不同面重复接入时，OC 可以为每个独立接口提供不同的组件地址。一个方块同时支持 OC2 的通用能力与原生 OC 驱动时，脚本也能看到两类不同的地址。机器人的内部总线不提供原生 OC 节点。

## 从 Lua 确认实际接口

在 OpenOS II 中将以下脚本保存为 `inspect.lua`，用 `oc1 inspect.lua` 运行。脚本只查询组件提供的方法，不修改机器。

```lua
local component = require("component")
for address, kind in component.list() do
  print(kind, address)
  local methods = component.methods(address)
  if methods then
    for name in pairs(methods) do
      print("  " .. name)
    end
  end
  for name, info in pairs(component.fields(address) or {}) do
    print("  " .. name, info.getter, info.setter)
  end
end
```

连接储能设备后，可用以下脚本测试一次实际读取。GT 的字符串接口可以保留大容量数值的十进制精度。`component.methods` 返回的布尔值表示方法能否直接调用，值为 `false` 的同步方法同样可用。

```lua
local component = require("component")
for address, kind in component.list() do
  local methods = component.methods(address) or {}
  if methods.getStoredEUString ~= nil then
    print(kind, address, component.invoke(address, "getStoredEUString"))
  elseif methods.getStored ~= nil then
    print(kind, address, component.invoke(address, "getStored"))
  end
end
```

## 驱动范围

OC2 调用 `li.cil.oc.api.Driver.driverFor(world, x, y, z, side)` 获取当前服务器已经注册的方块驱动。按 OC 的 `SidedBlock` 接口约定，传入目标方块上与总线接口接触的面。OC 1.12.68 的 `Adapter.neighborChanged` 实际传入从转接器指向方块的方向。若某个第三方驱动依赖原生转接器的这一差异，可改用原生转接器。AE2 的多数部件驱动会遍历整根线缆，调用其方法时另传部件所在的面。

OC 在自己的注册表中合并同一面命中的驱动、决定最终名称和方法，再返回 `ManagedEnvironment`。OC2 沿用其标识、返回值转换与回调限制。驱动是否已注册取决于服务端安装的附属模组、版本和配置。

以下示例来自 GTNH OpenComputers 1.12.68 和本次提供的 Computronics 源码。它们说明可供原生驱动处理的目标，具体组件名和方法以当前网络查询结果为准。

| 目标 | 原生驱动中的例子 | 参考位置 |
| --- | --- | --- |
| ME 控制器与 ME 接口 | `me_controller`、`me_interface`，可查询网络物品与流体 | OC 的 `integration/appeng/ModAppEng.scala`、`DriverController.scala`、`DriverBlockInterface.scala`、`NetworkControl.scala` |
| AE2 线缆部件 | 输入、输出、存储总线和接口的驱动 | OC 的 `integration/appeng/DriverImportBus.scala` 等，AE2 的 `parts/layers/LayerSidedEnvironment.java` |
| GT 机器和 ME 输入设备 | `getStoredEUString`、`getEUCapacityString`，ME 输入总线和输入仓的设备回调 | OC 的 `integration/gregtech/DriverEnergyContainer.java`、`DriverLSC.scala`、`DriverMEInputHatch.scala` |
| IC2 储电与发电设备 | `getStored`、`getOfferedEnergy` | OC 的 `integration/ic2/DriverEnergyStorage.java`、`DriverEnergySource.java` |
| Computronics 扩展驱动 | 按其配置注册的 GT 机器、电池箱、AE2 空间 IO、Ender IO 等方块驱动 | Computronics 的 `oc/IntegrationOpenComputers.java` |

## 生命周期与限制

- `DeviceBus` 只收集已加载的总线接口。一个接口 UUID 只建一个驱动环境。目标面已有原生节点时不再创建第二个环境。对于 `SidedEnvironment` 检查指定面的节点，对于注入了 `Environment` 的 `SidedComponent` 还要满足 `canConnectNode`。
- `NativeDrivers` 在总线拓扑变化时重新匹配，并按 `RECHECK_TICKS` 定期复查驱动注册结果。挂载时和执行组件回调前会通过 `WorldDevices.canAccess` 检查目标区块、模拟玩家操作权限及 Forge 交互事件。命令方块不接入。
- `DriverContents` 额外核对 GT 的 MetaTileEntity 和 AE2 线缆六面所装部件的对象身份。即使宿主方块实体没变，替换同类部件也会使旧组件及其值句柄失效。改动后重新枚举，不要一直沿用旧代理。
- `DriverAttachment` 只管理本次驱动创建、尚未入网的组件。挂载到 OC2 的组件仅其直接邻居可见，原本隐藏的组件保持隐藏。需要在整个 OC 网络公开组件时请使用原生转接器。组件可见性与 OC 信号可达性各自遵循原生规则。
- 环境按 `canUpdate()` 接收更新。保存时记录接口 UUID、坐标、面、方块名和环境类型。卸载、总线冲突或断开时移除驱动节点，恢复时仅匹配的记录会传给 `ManagedEnvironment.load`。OC 复合环境另行检查内部驱动组合。
- OC2 的 `Context` 只提供原生桥已实现的能力。某些附属回调还要求真实 OC `Machine`、特定升级卡或特定玩家身份，遇到此类限制应使用对应原生 OC 设备。AE2 安全权限、分块加载状态与模组自身的开关仍然生效。

## 核验

`DriverAttachmentTest` 使用 OC 的 Java 接口、Minecraft NBT 及记录节点操作的测试替身，覆盖更新、连接失败回滚、被动和隐藏组件、脱离、同面存档恢复、分面判定与部件替换。真实 OC 网络和驱动的独立核验见[联动表](mod-compatibility.md#核验范围)。游戏内联调还需在安装目标模组的服务端上运行上述脚本，对比连接、移除设备、重载区块前后的组件地址和实际返回值。
