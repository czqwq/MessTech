# ME物品共享接口（Exposer）

在 ME终端查看、取出或存入 RS 网络中的物品。物品保存在原来的 RS 存储中，拆掉接口或ME存储总线不会搬走物品。流体和可合成样板不通过这个接口共享。

## 制作和连接

在基础组装机选 **15 号**，放入 1 个机器外壳、2 个线缆、1 个成型核心、1 个破坏核心和 1 个高级处理器。加工 10 秒得到 1 个 `refinedstorage:exposer`。高级处理器也能在 LV 制作，详见[配方表](recipes.md)。

1. 把 Exposer 接到有电的 RS 网络，默认耗电 6 RF/t。方块上的双箭头亮起表示 RS 设备已启用。
2. 将 **ME存储总线** 贴在 Exposer 任意一面，另一端用 ME 线缆接到有电且有可用频道的 AE2 网络。
3. 在 ME终端查看物品。若希望优先存入 RS，可在ME存储总线上提高存储优先级。右键 Exposer 可以设置红石控制和访问模式。

| Exposer 模式 | ME终端显示 RS 物品 | AE 写入 RS | AE 从 RS 取出 |
|---|---|---|---|
| 存入和取出 | 是 | 是 | 是 |
| 仅存入 | 否 | 是 | 否 |
| 仅取出 | 是 | 否 | 是 |

以上还需满足ME存储总线的访问模式、过滤器和两侧权限。总线默认只显示能取出的数量。允许显示不可提取物品时，RS 仅存入介质内的物品也可以显示，仍无法取出。

## 权限和排查

- RS 网络有权限管理器时，给放置 Exposer 的玩家授予打开和相应的存入、取出权限。有ME安全终端时，AE 网络的所有者应为该玩家。没有ME安全终端时，由该玩家放置ME存储总线。成功接入后，AE 端各用户的操作由 AE 自己的权限控制。
- 同一对 RS 与 ME 网络每个方向只使用一条有效连接，避免重复显示和重复模拟。建议每对网络接一条双向总线，在该总线上配置过滤器。冗余总线可以在原连接失效后接替，过滤器不会合并。独立的 ME 网络可以分别连接。
- 若 ME 看不到物品，先检查两端供电、频道、红石、权限与总线过滤器，再检查 RS 终端能否取出该物品。RS 换盘、换网、断电或恢复后，缓存的总线会在刷新时更新库存。
- 写入按 RS 原有优先级、过滤和容量分配。普通满盘拒收的余量交还 ME。**开启销毁多余资源后，符合销毁条件的余量也会被 RS 接收并销毁。** 详见[存储说明](storage.md)。

## 实现位置

- [Exposer](../../src/main/java/com/refinedmods/refinedstorage/legacy/integration/ae2/Exposer.java) 通过 AE2 的 `IExternalStorageHandler` 仅注册物品通道。[ExposerMonitor](../../src/main/java/com/refinedmods/refinedstorage/legacy/integration/ae2/ExposerMonitor.java) 处理访问检查、模拟、实际存取及变更通知。
- [ExposerNetwork](../../src/main/java/com/refinedmods/refinedstorage/legacy/integration/ae2/ExposerNetwork.java) 按网络对选择读写连接，防止转发回同一库存。[ExposerIndex](../../src/main/java/com/refinedmods/refinedstorage/legacy/integration/ae2/ExposerIndex.java) 按物品、元数据和 NBT 汇总数量，使用 `long`，普通变更仅重查受影响的物品。
- 配方见 `RSRecipes.automation`，默认耗电见 `DefaultEnergyUsage.EXPOSER` 和 `PowerCosts`，测试见 [ExposerMonitorTest](../../src/test/java/com/refinedmods/refinedstorage/legacy/integration/ae2/ExposerMonitorTest.java)。
