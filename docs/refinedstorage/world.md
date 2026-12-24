# 成型面板与破坏面板

两种面板都只操作正前方一格。把面板接到通电的网络，调整朝向，右键设置过滤器和红石控制。目标区块未加载时暂停。放置、挖掘或取液前还会检查目标周围一格的区块，避免直接的方块邻居通知加载区块。

| 面板 | 默认行为 | 物品模式 |
| --- | --- | --- |
| 成型面板 | 按过滤器从网络取出方块，放在前方空气格。烟花会点燃发射。 | 抛出物品，通常每次 1 个。堆叠升级允许每次最多 64 个，仍受物品堆叠上限限制。 |
| 破坏面板 | 模拟持钻石镐挖掘，按目标方块过滤，收集本次挖掘新生成的掉落物。 | 按掉落物本身过滤，只拾取前方格内没有指定所有者且已过拾取延迟的物品。 |

成型面板需要设置过滤器。默认调度从首个可用资源开始，也可选轮询或随机。自动合成升级会为缺少的资源请求合成。破坏面板默认使用空黑名单，允许所有可采集的目标。装入精准采集升级后优先使用精准采集，否则选择已装入的最高时运等级（I 至 III）。两种面板各有 9 个过滤槽和 4 个升级槽，基础操作间隔为 20 tick，每个速度升级缩短 2 tick。

成型面板还能使用 1.7.10 的种子类物品种植小麦、胡萝卜、马铃薯和地狱疣，或放置甘蔗、红石等物品。面板检查正前方空气格以及下方的支撑方块，再从支撑方块的上表面放置。种植需要合适的土壤。过滤槽会显示缺料、已请求合成、合成未能启动和退回受阻等状态。自动合成升级按过滤槽分别计时，两次请求至少间隔 20 tick，切换过滤资源后重新判断。

成型面板的流体过滤器在两种模式下都放置流体，破坏面板在默认模式下抽取源方块。每次处理一桶（1000 mB），支持原版水、岩浆以及能模拟整桶抽取且不带方块实体的 Forge `IFluidBlock`。流动中的原版液体不可抽取。带有 NBT 的流体不会被转换成普通世界方块，炎热维度禁止直接放水。

## Forge 交互和余量

模拟玩家使用生存模式，名称为 `[RefinedStorage]`，UUID 为 `f534e2ed-3abe-4273-b9ec-ea2ecb31da16`。领地保护可按此身份授权。面板检查出生点保护和 `PlayerInteractEvent`，方块放置走 `ItemStack.tryPlaceItemIntoWorld`，采掘走 `ItemInWorldManager.tryHarvestBlock`。流体操作分别触发放置和破坏事件，取消放置时恢复快照。拾取会触发 `EntityItemPickupEvent`。面板不会自动放置或挖掘权限管理器和命令方块。

成型面板在执行操作前从网络扣除实际资源。放置取消或生成失败时尝试返还。若外部库存只允许抽取，或网络在操作中断开，面板会把尚未返还的资源写入自身的 `rsWorldReturn`，暂停后续操作并重试。破坏面板抽取流体后若网络临时无法接收，也使用相同的保存方式。正常拆下的面板携带这份余量，重新接入有空间的网络即可返还。配置卡不复制余量。

取液时还会检查 `FillBucketEvent`。如果其他模组已经处理了装桶，面板只在源方块已移除且返回的流体种类、标签、体积均匹配时入网，避免二次抽取。面板自行抽取时会捕获方块快照，实际抽取量不符或源方块仍存在时恢复快照。若网络或方块回调在本次操作中拆掉面板，面板物品会等操作结算后才掉落，只携带最终未退回的部分。

采掘前会模拟存入预计掉落。带方块实体的方块只按对应方块物品预估空间，因为 GT5U 的 `BaseMetaTileEntity.getDrops()` 会触发 `onBaseTEDestroyed()`。实际掉落由 Forge 和方块自身决定，存不下的部分留在世界里。1.7.10 服务端没有通用的客户端选取方块接口，无法安全确定对应物品的模组方块会跳过。

## 实现依据与复测

- 上游 `refinedstorage-common/.../constructordestructor/` 下的 `ConstructorDestructorConstants`、`ItemDropConstructorStrategy`、`BlockBreakDestructorStrategyFactory` 和 `upgrade/UpgradeContainer` 提供间隔、堆叠与附魔规则。移植版复用上游三种 `SchedulingMode`，槽位由 `legacy/RSSlots.java` 决定。
- 运行入口见 `legacy/RSNode.updateEntity` 和 `legacy/world/RSWorld.tick`，面板行为分别见 `WorldConstructor`、`WorldDestructor`、`WorldFluids` 与 `WorldPlayer`。流体单位采用 Forge `FluidContainerRegistry.BUCKET_VOLUME`。
- 建议在游戏中分别复测普通石头与精准采集、黑白名单、成组抛出、拾取延迟、水源与流水、保护事件取消、已满网络及带余量面板的拆放。上游 `refinedstorage-neoforge/.../constructordestructor/ConstructorTest.java` 和 `DestructorTest.java` 可供对照。
