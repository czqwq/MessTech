# AE2 超 long 汇总数量

范围：多个正常物品/流体库存的同一种资源合计超过 `Long.MAX_VALUE`，每个底层库存和每次请求仍使用 long。
目标依赖为 AE2 `rv3-beta-1095-GTNH`；普通 AE2 磁盘容量与超 long 的单次合成需求不在此补丁范围内。专用矿物词典磁盘另有 UUID 世界存档，并为其单条物品数量保存精确整数。

## UUID 矿物词典存储盘

- `MEOreStorageDisk` 的通用盘按 TakoTech 默认规则接收 `ore`、`rawOre`、`crushed`、`dustImpure`、`dustPure` 前缀。粉碎矿专用盘排除洗净矿和离心矿。普通粉专用盘排除含杂粉和洁净粉。矿典规则只限制写入，旧盘中的物品仍可取出。
- 第 1 格放一张无库存、无升级的 AE 64k 物品盘。唯一一张 AE 矿典卡放在第 2 至第 8 格，依次合成通用、矿石、粉碎矿、洗净矿、离心矿、含杂粉、洁净粉盘（元数据 0 至 6）。其余格必须为空，禁止平移和镜像。宝石盘和普通粉盘保留物品，无合成配方。
- 矿物盘的配方输出不带 UUID。AE2 的 `PatternHelper` 会缓存配方结果，分子装配室每次复制该结果。服务端在 ME 箱或驱动器中首次挂载，或首次实际写入时才给每张实物盘分配独立的 UUID。已有 UUID 继续使用原库存。
- 每盘最多 `Integer.MAX_VALUE` 种，达到上限后仍能增加已有类型的数量。单次存取按 long 处理，单条库存使用 `BigInteger`，向 AE 列表提供 `IAELargeCount` 精确值，终端显示和同步沿用下文的 AE 数量扩展。

## 物品盘和流体盘的存档与交换

- `MTDiskSavedData` 保持两份主世界数据的原格式。矿物盘使用 `messtech_ore_disks` 中的 UUID 键，无限盘使用 `messtech_infinite_disks` 中的 `UUID:通道 ID` 键。每个键只在首次访问时解码，多个处理器共享一个 `MTDiskContents` 索引。读档清空索引，保存时只重新编码变更过的盘。
- 同一资源按 AE2 身份合并。存档保留 `Cnt` 的 long 投影，超过上限时另写十进制 `messtechExactCount`。无法解析的物品、流体和数量按原始 NBT 保留，避免写入其它资源时丢失。读取库存时返回副本，单次存取只采用请求的 `getStackSize()`。例如，合成 CPU 退回超过 long 上限的流体时，未扣减的余量留待下一次退回。
- 集成装配通过 `MTDiskTransaction.apply` 使用矿物盘和无限物品盘。模拟与实际执行均验证全部扣减数量、矿词或分区限制及最终种类数。同类材料累计校验，新增材料不能抵扣本次缺口。仅实际执行通过后才更新受影响的记录并通知共享库存的网络。调用方负责保存实物所在槽。

## 数量与请求

- `IAELargeCount` / `AELargeCount`：只在真实汇总量超过 `Long.MAX_VALUE` 时附加 `BigInteger`，AE2 `getStackSize()` 对外继续返回 `Long.MAX_VALUE`。普通数量不分配大整数状态。
- `MixinAEStack_LargeCount`：正向累加即将溢出时保留精确值；已超限数量上的增减使用精确值，降回 long 范围后释放附加状态。`setStackSize` 表示替换数量，`reset` 表示清空，两者均清除附加状态；普通负数差量不变。
- `MixinAEItemStack_LargeCount` / `MixinAEFluidStack_LargeCount`：`add` 同时保留来源条目的精确数量，`copy` 传递附加状态。
- 两类列表 mixin 覆盖 `ItemList`、`HashBasedItemList`、`FluidList` 的 `addStorage`。AE2 原有 `NetworkItemList` 的跨网络过滤/去重不变，中间网络和最终列表的合并均保留超限量。
- `NetworkInventoryHandler.getAvailableItem` 既有封顶逻辑现在能够读取合法正数；`MECraftingInventory` 不再收到溢出负数。`extractItems` 仍按每次 long 请求量和剩余需求访问各底层库存。
- `MixinAEPlatform_QuantityDivision` 修复非负数量 `ceilDiv` 的中间加法溢出，公式为 `a / b + (a % b == 0 ? 0 : 1)`。
- `MixinAEPlatform_InventoryChanges` / `AEInventoryChanges` 先扫描有无扩展数量。已按身份去重的普通物品和流体列表可直接回到 AE2。跨网络列表还会检查所有正数的合计是否可能超过 long，只有可能超限时才建立精确数量表。按资源身份合并各网络贡献，再用真实总量做差，避免 `setStackSize(-getStackSize())` 丢失超限部分。通知差量限制在 `[-Long.MAX_VALUE, Long.MAX_VALUE]`，保留方向与非零变化，通知条目不携带大数量状态。

## 同步与终端

- 对物品/流体的 `AEStack.writeToPacket`，使用首个 mask 的低位 bit 0（1095 中废弃的 priority-size 位）标记扩展。仅超限条目在原有数量字段后追加 unsigned-short 字节长度和 `BigInteger.toByteArray()`。
- 普通条目的编码不变。解码会校验长度及数值，并在资源 ID 无效时仍消费扩展，避免破坏下一条记录的边界。
- 扩展长度最多 256 字节，仍受 AE2 原有每条 2 KiB 包缓冲限制约束；资源身份/NBT 本身占用的空间也计算在内。
- **客户端与服务端必须配套安装此补丁**。旧客户端无法消费超限条目的扩展。扩展随条目发送，不依赖另一个包的到达顺序；新终端、刷新、条目删除和回落至 long 范围均沿用 AE2 原有生命周期。
- `MixinAEStack_LargeCountRender`：数量角标显示真实汇总量，沿用原字体宽度，SI 后缀扩展至 `Z/Y/R/Q`，更大时用科学计数法。
- `MixinAEGuiMEMonitorable_LargeCount`：原有库存提示显示带分组符的完整整数。
- `MixinAEItemSorters_LargeCount` 按真实数量排序；`MixinAEItemRepo_LargeCount` 确保两个 long 投影均为最大值时，真实数量变化仍触发数量排序刷新。合成模式、搜索和视图过滤保持原语义。
- 物品数量单位为个，流体沿用 AE2 的 mB 单位。界面使用原有语言键，不增加说明文字。

## 验证范围

`MTDiskContentsTest` 覆盖无法解码条目的保留、同一盘索引复用、数量回落、单次 long 上限、多种材料的整批校验、普通快照跳过建表。该测试使用接口替身，未覆盖游戏内实际挂载、网络通知和分子装配室。

`src/test/java/com/MessTech/common/ae/AELargeCountTest.java` 覆盖 long 投影、包扩展往返与连续记录边界、非法/截断数据拒绝、E/Z 等数量格式边界、最大 long 请求的向上取整。
`src/test/java/com/MessTech/common/ae/AEInventoryChangesTest.java` 覆盖超限快照回落时的微小差量、相同超限快照无通知、超大增减的双向封顶、同资源的多网络贡献、资源增删及普通快照回退；使用接口替身，不代替实际 Mixin 应用验证。

2026-12-12：使用项目本地 `gradlew.bat` 和既有 `D:/gradle_cache`，经自动审核授权后验证：

- `--offline spotlessApply compileJava test --tests com.MessTech.common.ae.AELargeCountTest --stacktrace`：格式化、主代码与测试代码编译成功；首次测试任务为 `NO-SOURCE`，不计为测试通过。
- `--offline --no-configuration-cache test --tests com.MessTech.common.ae.AELargeCountTest`：六项测试实际执行，0 failures、0 errors、0 skipped。首次生成 JVM 降级测试目录后，禁用配置缓存重跑可正常发现测试。
- `git diff --check` 通过；未修改 Gradle home、wrapper 或依赖版本。

同日修复审查发现的快照做差问题后，经自动审核授权，使用同一本地 wrapper/缓存执行 `--offline --no-configuration-cache spotlessApply compileJava test --tests 'com.MessTech.common.ae.*Test'`，结果为 BUILD SUCCESSFUL；五项新增快照回归测试和六项既有数量测试均实际执行，共 11 项，0 failures、0 errors、0 skipped。

Mixin 的运行时应用、真实网络中的终端交互与自动合成仍需游戏内验证；编译及单元测试不等价于该验证。
