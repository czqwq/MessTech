# Refined Storage 供电

普通控制器和已放置的便携网格可从任意侧接入 RF 或 IC2 EU。无线网格、无线自动合成监视器、便携网格和控制器的物品形态也可充电。物品的 IC2 等级为 1，常规传输上限为 32 EU，适配 GT5U 的 LV 充电槽。所有这些设备只接收外部电力。创造模式版本无需充电。

## 容量与负载

`config/refinedstorage.cfg` 的 `energy` 分类在预初始化期间读取，修改后重启游戏与服务器。容量以 RF 为单位。默认数值来自上游 `refinedstorage-common/.../content/DefaultEnergyUsage.java`，本地副本为 `legacy/power/DefaultEnergyUsage.java`。类别和键见 `RSEnergy.configure`。

| 键 | 默认值 | 含义 |
| --- | ---: | --- |
| `requireEnergy` | `true` | 关闭后跳过网络和终端的能量消耗，关闭外部充电输入 |
| `controllerCapacity` | 1000 | 控制器容量 |
| `portableGridCapacity` | 1000 | 便携网格容量 |
| `wirelessGridCapacity` | 1000 | 无线网格容量 |
| `wirelessAutocraftingMonitorCapacity` | 1000 | 无线自动合成监视器容量 |

网络的每刻开销由 `RSEnergy.usage` 和 `RSNetwork.power` 计算。磁盘驱动器基础开销 10 RF/t，每张盘增加 4 RF/t。网格消耗 10 RF/t，合成网格和样板网格各 14 RF/t。比如只连接一台控制器、一个装有一张盘的驱动器、一台普通网格与线缆，合计为 24 RF/t。[Exposer](exposer.md) 默认额外消耗 6 RF/t，可在 `exposer` 分类下修改 `energyUsage`。升级、已安装的样板、安全卡另计。中继器两端所在的网络分别承担对应的开销。

无线终端和便携终端打开、存入或取出时按上游默认值每次消耗 5 RF。容量请保留足够的操作余量。普通控制器的容量也应覆盖整网至少一刻的用量。

便携终端的 `portablegrid.openEnergyUsage`、`insertEnergyUsage`、`extractEnergyUsage` 分别控制开启、存入、取出能耗。已放置的便携终端支持红石模式，关闭后仍可进入界面更改模式或取走磁盘。手持使用不检查红石信号。

登录时，`PowerDisplay` 同步服务器的容量、耗电开关和各手持设备的三项操作费用。物品提示按服务器配置显示。旧服务端只提供容量时，客户端会省略费用提示。建议服务端和客户端同步更新。

## 兼容与持久化

- `RSPoweredNode` 通过 IC2 的 `EnergyTileLoadEvent` 和 `EnergyTileUnloadEvent` 注册与注销接收端。电网动态输入等级沿用 IC2 `Grid` 对 `Integer.MAX_VALUE` 的处理规则。GT5U 直接对 `IEnergySink` 发包时也走相同的输入逻辑。
- 转换率读取 GT5U 的 `GregTechAPI.mEUtoRF`，即每 100 EU 对应的 RF 数。`PowerConversion` 在计算需求与余量时同时计入之前的小数。GT5U 的 `GTModHandler.chargeElectricItem` 会把实际扣费转换成整数 EU，整包充电的最后尾数向上计费，避免截断后零成本充满。纯 RF 只接收可容纳的整数。
- 设备存档中整 RF 使用 `RSNode.energy`，零头保存在 `RSNode.data` 的 `rsRemainder`。物品栈仅使用 `rsEnergy` 与 `rsRemainder` 保存电量。放置与掉落走 `RSEnergy.readDrop` / `writeDrop`，保留颜色、绑定与磁盘标签。IC2 与 RF 读取同一份电量。
- 控制器显示沿用 `ControllerNetworkNode.getState` 的 1%、30%、40% 三个分界。渲染所需容量随方块同步，以服务器配置为准。
