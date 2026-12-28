# 1024 格建筑高度

MessTech 内置 [Extended Height 1.1.4](https://github.com/Grihail/extended-height/releases/tag/1.1.4) 的固定高度模式。开启后，对新旧 Forge 维度请求 **Y=0～1023**，包括 RWG2 主世界、下界、末地和动态创建的 PersonalSpace 私人维度。区块列由 16 段扩为 64 段。保留原来的地形生成器、矿脉分布规则、下界顶层基岩和私人维度初始地层设置。新空间主要供建筑使用。

## 安装与升级

1. 停服并退出客户端。升级旧世界之前备份**整个存档和配置目录**。先在副本上尝试，尤其是装有自定义区块存储、光照或地形模组的服务器。
2. 客户端和服务端同时替换 MessTech 正式 jar。保留 GTNH 的 UniMixins，移除单独安装的 Extended Height，避免重复加载。不要与 CubicChunks 等其他高度扩展并用。
3. 扩高默认关闭。早期加载器与正式配置的默认值均为 `false`。缺少 `config/MessTech.cfg`、缺少开关或开关被注释时，不加载扩高补丁，也不修改光照配置。使用扩高存档时，请在两端按下方示例显式设为 `true` 并重启。无需调整 `server.properties` 的 `max-build-height`。关闭开关不会自动恢复此前修改过的光照设置。

```text
general {
    B:ENABLE_EXTENDED_HEIGHT=true
    I:HEIGHT_EXCLUDED_DIMENSIONS <
     >
}
```

这是配置片段，合并至原有的 `general` 分组。排除列表每行一个整数维度 ID，留空即覆盖全部适用维度。在首次扩高前填入 `-1` 可保留下界的原高度。已扩高的维度即使加入排除列表也不会降低。服务端日志的 `block Y range` 行列出实际范围和 `World.getHeight()`。模组自己指定高度或采用特殊存储时，实际值可能不同。

## 自动兼容与存档

- `HeightLoadingPlugin` 在早期读取开关。启用时将 ArchaicFix 的 `config/archaicfix.cfg` 中 `B:enablePhosphor` 改为 `false`，并覆盖已经读入的字段。如果文件还不存在，会提前创建这个配置项，以便后加载的 ArchaicFix 首次启动就读取正确值。如果已有文件，首次修改前保留 `archaicfix.cfg.before-messtech-height`。上游 `HodgepodgeOverrides` 会主动关闭 `earlyChunkTileCoordinateCheck`，以免高处的方块实体被判越界。
- 新维度按 ID 注册。已有普通 Anvil 区块的维度首次加载时，先备份 `level.dat` 为 `level.dat.before-messtech-height`，然后原子更新高度表。多个维度共用第一份元数据备份，不覆盖它。原区段保留绝对 Y，加载时分配扩展后的区段数组，空区段按空气处理。未经访问的区域文件不需要批量重写。已有扩展高度的存档保留下界，不缩小更高的上限。
- **元数据备份不含区块**。设置为 `false` 后，加载带扩展高度标记的世界会被阻止，以免丢失高层区段。继续游玩需要重新启用。回退到扩高前须还原整套备份，不能只替换 `level.dat`。
- 没有改动其他模组内部自己的坐标限制。下界传送门搜索、其他模组的跨维度传输和客户端高空渲染仍需结合具体整合包检验。OC2 世界显示器同步改为三个 int，版本升到 `1.1.1-mc1.7.10`，两端须一起更新。

## 源码与构建

`MixinWorldProvider_ExtendedHeight` 在 `WorldProvider.registerWorld` 返回前调用 `MTWorldHeight.request`，早于上游 `MixinWorld.eh$resolveRange`。不能仅在开服时枚举 ID，私人维度可能在运行中创建。`MixinSaveHandler_HeightGuard` 保护已扩高的存档。`WorldEvent.Load` 只报告实际高度。

上游固定在 [36068c7](https://github.com/Grihail/extended-height/tree/36068c76fff9e9b41a37bcfc6f06bfe916669120)。`libs/extendedheight` 包含原包、源代码、校验值与许可证。构建分别使用开发和正式映射的类，替换独立加载入口。`MixinChunkProviderServerLayout` 使用 MixinExtras 的 `@WrapOperation`，保留 ArchaicFix 的 `populateChunkWithBiomes` 调用，随后按绝对 Y 整理生成的区段。发行 jar 的 `META-INF/extendedheight` 内附源码及许可。升级时需复查高度表格式、`RangeResolver` 和 Mixin 的加载顺序。

### BugTorch 兼容

BugTorch 的 `tweaks.excludeLogsFromTopSolidOrLiquidBlock` 会重写 `World.getTopSolidOrLiquidBlock`（正式环境中的 `func_72825_h`），让地表扫描跳过原木等方块。UniMixins 0.3.1 要求在已重写的方法中修改常量时，注入方的优先级必须高于重写方。同为 1000 时会在启动阶段报 `eh$topSolidLoop` 注入失败。

内置版仅将 Extended Height 的 `early.MixinWorld` 优先级设为 1001。两个 `@ModifyConstant` 仍各要求命中一次，分别处理扫描下界和空列返回值。BugTorch 的树木判定可以保持开启。开发包和正式包均由 `heightExcludes` 排除原版同名类，编译项目内的适配源码。

本次在 Forge 开发服务端使用 [BugTorch 1.3.1](https://github.com/jss2a98aj/BugTorch/releases/tag/1.3.1) 和 UniMixins 0.3.1，显式开启扩高，保留 BugTorch 的默认树木检查。导出的 `World` 字节码在同一方法内包含 `eh$topSolidLoop`、`eh$topSolidNone`、`isWood`、`isLeaves` 和 `isFoliage`。43 个加载维度均报告 1024 格。主世界 Y=1000 的石头和 Y=1023 的原木均通过放置与读取检查，Y=1024 放置被拒绝。5 项高度相关单元测试通过。此次运行记录位于本地 `tmp/height-bugtorch/fix.log`，未运行用户的 RFB 客户端。

## 隔离验证

在 Forge 1.7.10 开发服务端使用独立的超平坦测试档。测试日志和存档位于本地 `tmp/height-1024`，不随发行包分发。

| 检查 | 结果 |
| --- | --- |
| 定向测试 | `HeightLoadingPluginTest`、`MTWorldHeightTest`、`WirelessLinkTest`、`PacketsTest` 共 25 项通过。 |
| 关闭时新建旧高度档 | 未加载扩高补丁，保留原有 Phosphor 配置，Y=255 可放置，Y=256 被拒绝。 |
| 启用后加载旧档 | 与 ArchaicFix 0.8.2、PersonalSpace 1.0.41 一同启动。原有区域文件的维度 0 和 64 自动迁移，首份元数据备份和升级前的文件 SHA-256 一致。 |
| 维度 | 44 个实际加载的维度均报告 0～1023，包含私人维度 427、主世界 0、下界 -1 和末地 1。MobsInfo 的临时模拟世界使用自定义存储，仍按原高度处理。 |
| 主世界区块 (0, 0) | Y=80 金块、232 命名箱子、255 玻璃保留。Y=256 石头、512 铁块、1000 命名箱子、1023 钻石块成功写入，Y=1024 放置失败。 |
| 重启复查 | 7 次 `testforblock` 均命中，Y=1024 越界。直接读取区块 NBT，两个箱名 `Preserved` 和 `HighChest` 均保留。 |
| 关闭后误开扩高档 | 在独立副本上停用扩高，服务端按预期拒绝加载。比较 18 个区域文件和 3 个 `level.dat*` 文件，SHA-256 全部不变。 |

覆盖范围限于开发服务端和本地文件检查。未在完整生产整合包上验证客户端高空渲染、多人同步、RWG2 地形生成及其他模组的机器和传送行为。
