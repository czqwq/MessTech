# 1024 格建筑高度

MessTech 内置 [Extended Height 1.1.4](https://github.com/Grihail/extended-height/releases/tag/1.1.4) 的固定高度模式。开启后，对新旧 Forge 维度请求 **Y=0～1023**，包括 RWG2 主世界、下界、末地和动态创建的 PersonalSpace 私人维度。区块列由 16 段扩为 64 段。保留原来的地形生成器、矿脉分布规则、下界顶层基岩和私人维度初始地层设置。新空间主要供建筑使用。

## 安装与升级

1. 停服并退出客户端。升级旧世界之前备份**整个存档和配置目录**。先在副本上尝试，尤其是装有自定义区块存储、光照或地形模组的服务器。
2. 客户端和服务端同时替换 MessTech 正式 jar。保留 GTNH 的 UniMixins，移除单独安装的 Extended Height，避免重复加载。不要与 CubicChunks 等其他高度扩展并用。
3. 扩高默认关闭。早期加载器与正式配置的默认值均为 `false`。缺少 `config/MessTech.cfg`、缺少开关或开关被注释时，不加载扩高补丁，也不修改光照配置。要使用完整高度，请在两端按下方示例显式设为 `true` 并重启。无需调整 `server.properties` 的 `max-build-height`。关闭开关不会自动恢复此前修改过的光照设置。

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
- **元数据备份不含区块**。关闭补丁后可临时使用下方的兼容模式。要回退到扩高前的状态须还原整套备份，不能只替换 `level.dat`。
- 没有改动其他模组内部自己的坐标限制。下界传送门搜索、其他模组的跨维度传输和客户端高空渲染仍需结合具体整合包检验。OC2 世界显示器同步改为三个 int，版本升到 `1.1.1-mc1.7.10`，两端须一起更新。

## 关闭扩高后打开已扩高的存档

补丁未加载且存档带有固定高度表时，实际启动世界才会使用 FML 的 `StartupQuery.confirm`。浏览存档列表、创建普通世界或载入未扩高的存档不会触发此提示。同一次启动中各维度共用确认结果。退出再进入时重新询问。

- 单人游戏点击「是」备份后进入，点击「否」取消加载。独立服务端在控制台输入 `/fml confirm` 继续或 `/fml cancel` 取消。若启动参数已有 `-Dfml.queryResult=confirm` 或 `-Dfml.queryResult=cancel`，FML 会自动回答，包括其他模组发起的确认。
- 每次确认后都会把整个存档目录打包到其同级的 `<存档名>-before-height-compat-*.zip`。请预留磁盘空间。备份失败、立方存储或无效高度表都会中止加载。兼容模式不改开关，联机两端的开关仍须一致。
- 在高度表列出的维度中，标准 Anvil 区块只加载 Y=0～255。越界区段、方块实体、实体及其骑乘链和计划刻暂不加载。保存时将这些记录合回区块，保留低层修改和 `level.dat` 的高度表。登录位置越界时尝试在原位置或出生点下方找到安全落脚处，找不到会记录警告。重新启用扩高并重启即可加载保留的区段。
- 兼容模式会正常写档。高低层之间的机器、管线、光照和跨层逻辑可能受到影响。第三方独立存储及其全局网络状态不在区块合并范围内。不要移除 MessTech 后用原版直接打开此存档。如需撤销兼容模式下的所有改动，停服后将完整 ZIP 解压到空存档目录。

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

### 关闭补丁的兼容模式验证

使用带 BugTorch 1.3.1 的独立测试档副本，本地记录在 `tmp/height-compat/`。本轮高度相关测试共 10 项通过，包含模拟箱子物品、骑乘链、计划刻、负高度区段及重复保存。

| 操作 | 结果 |
| --- | --- |
| 关闭扩高并输入 `/fml cancel` | 启动中止，未生成兼容备份。两份世界元数据文件和 8 个区域文件的 SHA-256 不变。 |
| 输入 `/fml confirm` | 只询问一次。ZIP 完整性校验通过，除运行时锁文件外，原存档的 204 个文件内容逐一相同。 |
| 在兼容模式中编辑和保存 | Y=120 金块和 Y=255 玻璃可写入并读回，Y=256 放置被拒绝。保存后的 43 个维度高度记录与原档相同，区块 (0, 0) 第 62、63 段的 NBT 内容一致。 |
| 重启并重新启用扩高 | 通过 5 次 `testforblock`，Y=120 金块、255 玻璃、256 空气、1000 石头、1023 原木与预期相符。再次保存后两个高层区段内容仍与原档一致。 |

覆盖范围限于开发服务端、单元测试和本地文件检查。未实际操作单人确认界面，也未在完整生产整合包上验证客户端高空渲染、多人同步、RWG2 地形生成及其他模组的机器和传送行为。
