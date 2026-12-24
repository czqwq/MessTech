# OC2 与原生 OpenComputers 模组联动

## 按目标选择接线

安装原生 OpenComputers，保留 `config/oc2.cfg` 中默认开启的 `opencomputers.allowOCComponents`。外部接线使用 OC2 计算机，机器人仅为内部升级建立私有 OC 网络。[接线和枚举脚本](drivers.md)给出了详细步骤。

| 目标 | 接法 | 在 OC2 上看到的内容 |
| --- | --- | --- |
| 已有 OC 节点的方块，例如 Computronics 磁带机、聊天盒 | 用原生 OC 线缆把目标与 OC2 计算机接在同一网络，确认接触面和可见性 | 目标原有的组件地址和回调 |
| 依靠 OC 方块驱动的机器，例如 GT、ME 控制器 | 用 OC2 设备总线，两端的总线接口分别对准计算机的非正面和目标方块 | 实际注册并匹配的 OC 驱动组成的组件，直挂组件仅对直接邻居可见 |
| 需要在多台 OC 计算机间共享组件，或需要原生转接器的升级槽 | 将原生 OC 转接器的启用面对准目标，再把转接器与 OC2 计算机接在同一 OC 网络 | 转接器发布的组件，包括装在转接器内的数据库升级 |
| 原生 OC 数据库升级和受支持的 Computronics 卡或升级 | 放入对应的计算机或机器人扩展槽，型号见 [Computronics 联动](computronics.md) | 各自的原生组件。机器人不开放外部 OC 方块驱动 |
| 未安装原生 OC，或只需访问普通库存、流体和 RF | 使用 OC2 设备总线 | `BusDevices` 可识别 `IInventory`、`IFluidHandler` 和允许接触面连接的 RF 设备，对应 `item_handler`、`fluid_handler`、`energy_storage`。Lua 兼容层将 RF 类型映射为 `energy_handler`。此路径不能提供下列 OC 专用回调 |

同一方块可能同时提供通用设备和 OC 组件，也可能在多个面或多个转接器上分别出现。OC 的 `Registry` 合并匹配的 `SidedBlock` 和旧 `Block` 驱动。`CompoundBlockDriver` 采用优先级最高的命名驱动给出组件名，`Callbacks` 让较高优先级的同名回调优先。更换附属模组、部件或配置后，重新检查实际地址、方法和属性。

## GT5、MessTech 和 Computronics

| 设备 | 条件和可查内容 |
| --- | --- |
| GT 能量容器和大型储能设备 | 原生 `DriverEnergyContainer` 提供 `getStoredEUString`、`getEUCapacityString`，`DriverLSC` 也能返回大整数的十进制字符串。保留字符串即可避免 Lua 数值转换损失精度。只有能量驱动时可能显示为 `gt_energycontainer` |
| GT 机器 | Computronics 的 `modCompatibility.enableGregTechMachines` 可增加 `gt_machine`、`getSensorInformation`、`getWorkProgress`、`getWorkMaxProgress`、`isWorkAllowed`、`getBatteryCharge`、`getCircuitConfiguration` 等，具体取决于机器接口。`setWorkAllowed` 在下一 tick 生效。数字箱另有 `enableGregTechDigitalChests` |
| GT 的 ME 输入总线和输入仓 | 原生 `DriverMEInputHatch` 使用优先级 10，分别命名为 `me_inputbus`、`me_inputhatch`。`getSlotSize()` 读配置槽数，`getConfiguration(1)` 从第一个槽读取，另有 `getAutoPull` 和 `setConfiguration` 等 |
| MessTech 的 `MTInventoryInputBusME`、`MTInventoryInputHatchME` | 继承上面两种 GT 输入设备。驱动的 16 个配置槽和 MessTech 配方检查时使用的完整 AE 库存快照分开。要查询全网库存，接入 ME 控制器或方块形态的 ME 接口。`MTMachinePatternInput` 继承 `MTEHatchCraftingInputME`，不能据此推断它也有上述配置槽 API |
| GT BEC 和数据服务器 | OC 的 `ModGregtech` 注册 `bec_diode`、`bec_io_node`、`bec_storage` 等驱动。GT 的 `TileEntityGTDataServer` 实现 `SimpleComponent`，用原生 OC 网络访问 `listData` |

在 OpenOS II 中将下列脚本保存为 `read.lua`，执行 `oc1 read.lua`。它按方法查找设备，避免把合并了多个驱动的组件漏掉。`component.methods(a)` 中的 `false` 表示同步方法。属性另由 `component.fields(a)` 列出。

```lua
local component = require("component")
for a, kind in component.list() do
  local m = component.methods(a) or {}
  for _, name in ipairs({"getStoredEUString", "getWorkProgress", "getSlotSize"}) do
    if m[name] ~= nil then
      local ok, value = pcall(component.invoke, a, name)
      print(kind, a, name, ok, value)
    end
  end
  local field = (component.fields(a) or {}).redstone_modes
  if field and field.getter then
    for id, mode in pairs(component.proxy(a).redstone_modes) do
      print(kind, a, id, mode)
    end
  end
end
```

## 机器人地质分析器

机器人装入 OC2 扫描模块后，OC1 脚本可使用 `component.geolyzer`。分析和写入数据库时，方向以机器人朝向为准。地下流体扫描只查询机器人所在区块。三项操作都要求目标区块已加载，并通过 `WorldDevices.canAccess` 的模拟玩家和 Forge 交互权限检查。

```lua
local component = require("component")
local sides = require("sides")
local geo = component.geolyzer
local info, reason = geo.analyze(sides.front)
if info then
  print(info.name, info.facing, info.gtMetaId, info["crop:name"])
  for _, line in ipairs(info.sensorInformation or {}) do print(line) end
else
  print(reason)
end
local oil, why = geo.scanUndergroundFluids()
if oil then print(oil.type, oil.quantity) else print(why) end
```

- `analyze(side[, options])` 在安装并开启原生 OC 联动时发布 `GeolyzerEvent.Analyze`，尊重 OC 的 `misc.allowItemStackInspection`。事件被取消时返回 `nil, "scan was canceled"`。未安装 OC 或关闭原生联动时提供 OC2 自有的邻接方块信息。OC2 原生 `inspect` 独立执行。
- 原生 GT 监听器可提供 `facing`、`sensorInformation`、`machineType`、`metaId`、`gtMetaId`，IC2 监听器提供 `crop:*`。原生 IC2 监听器会把扫描等级置为 4，因此仅向它发送已达到等级 4 的作物。未完成鉴定的作物返回 `nil, "crop has not been fully analyzed"`。IC2 计算空气质量时可能访问作物周围 3×3 区域，任一区块未加载时会拒绝本次分析。只返回已知的原版、GT、IC2 和 AgriCraft 字段，过滤附属追加的 NBT、对象和超长传感器数据。
- `store(side, databaseAddress, slot)` 将一个方块对应的物品及 `damageDropped(metadata)` 写入可见 OC 数据库，不携带方块实体和库存 NBT。槽位从 1 开始。成功写入原空槽返回 `false`，覆盖已有条目返回 `true`，无对应物品时返回 `nil` 和原因。调用会覆盖目标槽，请先确认槽位。
- `scanUndergroundFluids()` 返回本地化流体名称 `type` 和当前预期产量 `quantity`。GT5U 的 `UndergroundOil.undergroundOilReadInformation` 即使在读取模式也会把剩余量不超过 5000 的油田清零。适配层仅在已核对的 5.09.54.264 和 5.09.54.265 上只读访问 `STORAGE` 与 `ChunkData` 的两个取值方法，使用 GT 的区块数据缓存，不调用抽取接口。剩余量不超过 5000 时返回 0，超过时返回剩余量除以 5000 的整数部分。无矿脉时返回 `nil, "no underground fluid"`，无 GT、版本不符或接口发生变化时返回 `nil, "underground scan unavailable"`。

## AE2 和扩展

- **查整网**。原生 `DriverController` 和 `DriverBlockInterface` 分别提供 `me_controller` 和 `me_interface`，通过 `NetworkControl` 调用 `getStoredPower()`、`getItemInNetwork("minecraft:stone", 0)`、`getItemsInNetworkById({"minecraft:stone", "minecraft:dirt"})`、`getFluidInNetwork("water")`、`getCraftables` 等。先确认 AE 网络工作正常、设备在线且有权限。MessTech 的 `MTUltraDenseControllerBlock` 和 `MTUltraDenseNeutronControllerBlock` 复用 `TileController` 或其子类，符合该控制器驱动的类型检查，仍需满足 AE 频道模式等条件。
- **读取大型网络**。优先使用单项查询或按 ID 过滤，避免一次返回全网物品表超出 `OCValues` 和 RPC 的大小或嵌套限制。`local items = me.allItems()` 会返回可调用的 OC 值，逐次执行 `items()` 读取条目，结束后调用 `component.dispose(items)`。组件断开后重新取得迭代器和合成对象。
- **订阅变化**。`setItemEventSubscription(true)` 和 `setFluidEventSubscription(true)` 对应 `network_item_changed`、`network_fluid_changed`。原生 `SubscriptionBase` 从子环境发信号，事件地址可能与复合组件地址不同。断开后原生驱动会清理订阅，重新接入时用 `isItemEventSubscription()`、`isFluidEventSubscription()` 检查。大批量变动可能超过 `NativeBridge` 的信号队列或 `OCValues.signal` 的单次转换上限，库存监控脚本应定期主动查询校准。
- **配置部件**。面板形态的 ME 接口通过 `DriverPartInterface` 提供部件配置，查询整网请使用前述方块。输入、输出和存储总线可能在同一根线缆的不同面上，调用时按原生方法签名指定部件所在的世界面。接口终端有 `getInterfaces`、`getInterfacesByName` 等，存储工作台也有独立驱动。替换线缆部件后重新枚举组件。
- **依赖其他设备的回调**。例如 `store` 需要同一网络中原生 `DatabaseAccess` 可以找到的 `UpgradeDatabase`。可将原生 OC 的一至三级数据库升级装进 OC2 计算机扩展槽，也可以装在同网的原生 OC 转接器上，将其 `database` 地址传给回调。要求特定宿主的库存控制器等升级仍需安装在支持它们的 OC 宿主上。
- **附属和网络延伸**。AE2FC 增加流体接口及流体输入、输出、存储总线驱动。Thaumic Energistics 的源质相关驱动受 OC 默认黑名单影响。Computronics 的 `modCompatibility.enableAE2SpatialIOComponent` 可让 `spatial_io` 提供 `getCellSize`、`canTrigger`、`getInformation`。AE2 的 `LayerSidedEnvironment` 只在装有 OC P2P 的面暴露对应节点，`PartP2POpenComputers` 延伸的是原生 OC 网络。

## Ender IO 和 RF

OC 的 `ModEnderIO` 只处理扳手识别。符合 CoFH RF 接口的设备可通过 OC 的 `integration/cofh/energy` 获得 `getEnergyStored` 和 `getMaxEnergyStored`。要访问专用回调，请另外核对 Computronics 的 `modCompatibility.enableEnderIOComponents`。

- `capacitor_bank` 可提供 `getAverageInputPerTick`。红石模式列表是属性，用 `component.proxy(address).redstone_modes` 读取。
- `power_monitor` 可提供 `getPowerInConduits`、`getPowerInCapBanks`。其他驱动覆盖部分机器进度、红石控制、IO 模式、真空箱、天气、收发器和传送板。
- Ender IO 的 `OCConduit` 和 `TileConduitBundle` 按连接面和颜色延伸原生 OC 网络。排障时检查导管颜色和相邻面的连接状态。原生 OC 导管及 AE2 的 OC P2P 都不能传输 OC2 设备总线或以太网数据。

## 其他模组与配置

下表列的是原生 OC 或附属模组已有的驱动。需安装对应模组并启用相应集成，驱动才可能匹配。OC 的物品转换器、扳手识别、机器人升级或专用宿主卡本身不会让 OC2 机箱获得对应插槽。

| 模组 | 原生驱动或附属功能举例 |
| --- | --- |
| IC2 | 储电、发电、作物、反应堆，按设备提供 `getStored`、`getCapacity`、`getOfferedEnergy`、`getHeat`、`getMaxHeat` |
| Blood Magic | 血之祭坛和仪式主石的 `getCurrentBlood`、`getTier`、`getCurrentRitual` |
| Thaumcraft | `getAspects`、`getInstability` 等，受下述默认黑名单影响 |
| Forestry | `getQueen`、`getDrone`、`getProgress` |
| Railcraft | `getTemperature`、`getTurbineOutput`、`getFuel`，Computronics 另有 `enableRailcraftRoutingComponents` |
| BuildCraft、EnderStorage | `getControlMode`、`getPipeType`，以及 `getFrequency`、`getOwner` |
| MFR DSU、AvaritiaAddons | `getStoredCount`、`getGhostItem` |
| ComputerCraft | OC 可为符合条件的 `IPeripheral` 提供驱动。能枚举到组件并不保证其阻塞调用、文件系统或 CC Lua 运行环境可以直接使用 |
| Storage Drawers、Draconic Evolution、Mekanism | Computronics 的 `enableStorageDrawersDriver`、`enableDraconicEvolutionEnergyStoragePeripheral`、`enableMekanismEnergyStoragePeripheral` 控制相关注册 |

以本次核对的原生 OC `application.conf` 为准，`integration.modBlacklist` 默认含 `Thaumcraft`、`thaumicenergistics`。原生 `integration.vanilla` 下的 `enableInventoryDriver`、`enableTankDriver` 和 `enableCommandBlockDriver` 默认关闭。OC2 还会排除命令方块和名为 `command_block` 的回调组件，包括原生转接器的复合子组件。`integration.peripheralBlacklist` 用于 ComputerCraft 的 `DriverPeripheral`，并非通用驱动黑名单。整合包可修改这些默认配置，请以服务端实际设置为准。

## 核验范围

[Forge 世界实测](port-status.md)列出了实际接线、启动客体并重开世界的组合。下表和后面的专项检查单独在模拟环境进行。

核对版本为 OpenComputers 1.12.68-GTNH、Computronics 1.9.13-GTNH、GT5 5.09.54.265、AE2 rv3-beta-1095-GTNH、Ender IO 2.10.51。原生驱动注册可从 OC 的 `integration/Mods.scala`、各模组的 `Mod*.scala` 和 Computronics 的 `oc/IntegrationOpenComputers.java` 追踪。Computronics 的开关及名称见 `reference/Compat.java` 和 `reference/Names.java`。

在独立 JVM 中使用真实 OC 网络、注册表、复合驱动、`Component.invoke`、Minecraft NBT 及下列实际驱动环境，模拟 FML 服务端判定、方块匹配和目标机器返回的数据。六组环境均完成挂载、调用、保存、移除和重挂。重挂后复合组件地址恢复，直挂组件在同一网络的非邻居上不可见。

| 组合 | 独立调用观察值 |
| --- | --- |
| GT 能量容器与 Computronics GT 机器 | 同一 `gt_machine` 返回字符串 `18446744073709551615` 和进度 `217` |
| IC2 储电 | `getStored()` 返回 `15000` |
| CoFH RF 与 Computronics Ender IO 电容库 | 同一 `capacitor_bank` 返回 RF 值 `1999999` 和 `redstone_modes` 的 4 种模式 |
| AE2 控制器 | `me_controller` 的物品、流体订阅初始状态均为 `false` |
| GT 的 ME 输入总线和输入仓 | `me_inputbus`、`me_inputhatch` 两组的 `getSlotSize()` 均返回 `16` |

另用一个同时实现 `IEnergyProvider` 与 `IEnergyStorage` 的测试方块实体，让注册表中的原生 RF、IC2 驱动实际执行匹配和创建。通过 `NativeDrivers` 检查了同面去重、连续 240 tick、初次扫描前读档、总线暂停、主节点或子节点断线、区块暂不可用后的地址恢复，以及权限被拒绝或检查中替换实体时拦截旧调用。该场景中的世界、总线扫描结果、权限事件和插卡架由测试替身提供。

还用 GTNHLib 的 `CapabilityProvider` 模拟了间接提供 `IBasicEnergyContainer` 的方块。原生 `DriverEnergyContainer` 用 `UNKNOWN` 匹配能力，再按总线接触面创建环境，`getStoredEUString` 返回了完整的无符号十进制字符串。该结果只适用于此驱动，部分原生驱动在创建环境时仍会将方块实体直接转为目标接口。

地质分析器在独立 JVM 中使用模拟世界和事件分发，调用 OC 的 GT 与 IC2 原生分析监听器，并在 GT5U 5.09.54.265 的实际区块数据存储中注入受控样本。扫描空矿脉、余量 0、1、5000、5001、12499 和 2147483647 后，记录的余量和修改标志均保持原值。Lua 5.4 侧使用模拟设备核对六面映射、选项、数据库槽位与取消结果。

其余型号和方法按源码核对。整合包中的区块重载、领地权限、AE 存储写入和合成、P2P 或导管转接、多人并发仍需结合服务器配置验证。实际联调时先执行[枚举脚本](drivers.md#从-lua-确认实际接口)，再用只读方法比对机器 GUI，并检查拆换部件、断开总线和重载世界后的重新发现。
