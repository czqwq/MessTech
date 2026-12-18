# AIC 工业加工模块

## 实现入口

Java 路径相对 src/main/java/com/MessTech/：

- common/machine/AIC/MTAICIndustrialModule.java：配方模式、原生条件、实际并行、BigInteger 预付、ME 扣料事务、long 产物缓存与存档。
- 同目录 MTAICPrecisionFormingModule.java、MTAICContinuousChemicalModule.java、MTAICPhaseSeparationModule.java、MTAICParticleCaptureModule.java：四种模块的配方池与机制。
- 同目录 MTAICIndustrialGui.java：配方切换与相分离结算开关；终端完全继承 GT 原生 MTE GUI。
- common/machine/loaders/MTMachineLoader.java：注册 ID 为 MT_ID + 89 / 90 / 91 / 92。
- common/recipe/MTAssemblyModuleRecipes.java：四条 UIV 研究装配线制造配方。

## 玩家使用

四种模块沿用现有 AIC 模块的 7×7×13 结构，各占一个 AIC 模块槽；无需新增环等级门槛。所有供电走机主的 GT 无线电网。

主结构的 `8` 位预留空气，无需准备隐形方块。`AICCoreSlot` 在成型后放置渲染锚点并绑定主机坐标，拒绝覆盖其他方块和其他主机的锚点。结构失效或拆机时清除本机锚点。锚点区块尚未加载时，`AICCoreRemovals` 在该维度记录锚点和主机坐标，等锚点载入后核对并清理。`TileEntityAICCore` 同步 StructureLib 的完整朝向，`AICRingStructure.writeTransform` 将渲染模型的 X、Y、Z 分别映射到结构的 +A、−B、−C，所以竖向、翻转和横向结构使用相同的环位置。

主机每次结构重检后按固定槽位顺序更新连接。保留资格的模块在重检期间继续工作。存档不保存连接权限，载入后须由运行中的主机重新授予。主机缺席、等待区块加载或槽位暂时不足时，已预付的工业任务保留剩余进度和产物，重连后继续，期间不再扣费，也不开新批次。已加载的模块本体结构损坏时，仍遵循 GT 停机规则。

使用普通输入／输出总线和仓室，或 GT 双输入仓／编程样板缓冲。每个双输入缓冲独立匹配，不将不同样板的材料拼成一个配方；普通接口按原生读取逻辑合并，并保留 ME 同类库存去重。

GUI 模块设置按钮放在黑色终端下方的灰色栏，位于连接状态与原生右侧黄色按钮之间：电压、配方模式、相分离概率余量结算（默认关闭）。配方模式左键下一项、右键上一项。进行中的任务禁止切换配方模式或概率结算模式，服务端也检查此限制。工业模块电压面板标为配方电压上限，用于限制单份原生配方的电压，可设置 1～Long.MAX_VALUE。

等离子和奇异模块也按面板上限检查单份配方的 EU/t。只有通过此检查，`MTEAICModuleBase` 才会用扩展安培计算并行。新默认上限为 `TierEU.RECIPE_MAX`，每批仍按处理电压除以 4 向下取整，至少 1 EU。仅这两类模块会将未标记旧存档的 2,000,000,000 EU/t 迁移到新默认值。旧存档无法区分这一数值是手动填写还是原始默认值。新设置写入 `AICVoltageLimitApplied` 标记后，手动填写相同数值也会保留。

终端直接继承 MTEMultiBlockBaseGui，不覆写终端容器、文字列表、尺寸或配方进度文字。删除自定义进度条、并行／耗电／机制状态行、NBT 产物控件及 1 tick 周期替代文字。配方显示读取原生 mOutputItems／mOutputFluids，使用 ParallelHelper.addItemsLong／addFluidsLong 将 long 总量拆成 int 数量的多组输出，原生 GUI 自动合并同类资源并显示数量和产率。

Waila 的活动状态、产物和进度使用 GT 原生字段与显示流程，只在实际加工时补充总耗电与耗电（EU/t），停机时不显示历史费用。软关机沿用 GT 的行为，完成当前配方后不再开工。实际触发 stopMachine 中断时清除当前任务与原生进度／产物。已经完成但尚未交付的资源仍在 long 缓存中，交付完毕后才开始下一批。

### FOG 对照

本地参考为 tmp/GT5-Unofficial-5.09.54.264/src/main/java/：tectech/thing/metaTileEntity/multi/godforge/MTEBaseModule.java 的 getActualParallel() 返回 int；普通模块使用 ProcessingLogic 与 gregtech/api/util/ParallelHelper.java。ParallelHelper.calculateItemOutputs／calculateFluidOutputs 用 long 计算总产量，再通过 addItemsLong／addFluidsLong 拆分；原生 MTEMultiBlockBaseGui.createItemRecipeInfo／createFluidRecipeInfo 合并显示 long 数量。因此 int 并行上限不代表产物总量只能到 2.1G。AIC 采用相同的拆分与原生 GUI 路径；单份输出为 1 时，INT_MAX 并行的产物就是 INT_MAX，单份输出大于 1 时总量可超过该值。

## 配方与数值

MTAICIndustrialModule.energy() 精确计算：ceil(原生 EU/t × 原生 tick × 实际并行 × 分子 / 分母)。中间值及无线付款为 BigInteger；并行最多 Integer.MAX_VALUE，不叠加原机超频。周期为 max(1, ceil(原生 tick / 速度))。

材料、long 输出容量、真实输出空间与无线余额共同限制并行。开工前按全部原生产物的最坏数量模拟输出保护，包含所有副产物和流体，因而小概率配方在普通接口下可能保守限制批数。ME 输出接口沿用 GT 的输出容量判断；之后实际回网拒收仍保留缓存。

### 精密成形模块

配方池：benderRecipes、extruderRecipes、wiremillRecipes、latheRecipes、formingPressRecipes、cutterRecipes、fluidSolidifierRecipes。

固定 64 倍速度。energyNumerator/energyDenominator：

| 本批实际并行 | 总 EU 系数 |
| --- | --- |
| 1～63 | 1/2 |
| 64～4095 | 3/8 |
| 4096～262143 | 1/4 |
| 262144～INT_MAX | 1/5 |

affordableParallel() 在四个固定折扣区间分别求可付批数，取最大合法值，避免用小批高价先缩掉能付得起的大批折扣。原生模具、NC 电路和其他输入仍需提供，材料与产物不放大。

### 连续化工模块

配方池：multiblockChemicalReactorRecipes、crackingRecipes、chemicalDehydratorRecipes、mixerRecipes。

| 稳态等级 | 速度 | 总 EU 系数 |
| --- | --- | --- |
| 0 | 32 倍 | 8/16 |
| 1 | 48 倍 | 7/16 |
| 2 | 64 倍 | 6/16 |
| 3 | 96 倍 | 5/16 |
| 4 | 128 倍 | 4/16 |

onBatchFinished() 只按成功完成的真实加工 tick 增加稳态，每 200 tick 一级、800 tick 封顶；本批参数在开工时确定，下批才采用新等级。新配方以零级计算，只有开工成功才切换身份并清空旧稳态。模式切换立即清空。

无有效加工累计 200 tick 降一级，此后每 100 tick 再降一级；不足一级的进度也会衰减。断连和停机同样计入空转，离线不增长。中途被 stopMachine 中断的任务不获得完成奖励。稳态、配方身份与衰减计时随控制器保存。

### 相分离模块

配方池：distillationTowerRecipes、centrifugeRecipes、thermalCentrifugeRecipes、electrolyzerRecipes、sifterRecipes。

固定 128 倍速度、总 EU ×1/4。蒸馏的全部馏分通过普通输出仓／ME 输出，不复制塔的逐层输出布局。

概率余量结算默认关闭，使用 GT ParallelHelper.calculateIntegralChancedOutputMultiplier() 的原生批量随机输出。开启后，每个原生配方、每个物品／流体输出槽独立计算：

n = 旧余量 + 原生输出数量 × 概率 × 实际并行；输出 n / 10000，保留 n % 10000。

中间乘法使用 BigInteger，产物总量转换为 long。余量只在付款及真实输入提取全部成功后随预付产物一同提交，失败不改变余量。它不增加长期期望，但将随机产量改成确定累计产量。

身份包括配方池、类、原生投入／产物与槽序、四种概率数组、EU／时长、特殊条件、NBT 敏感标记与物品／流体替代输入。最多记录 256 种有概率输出的配方；已记录配方继续结算，记录满时新配方回退原生随机。带非零且非 100% 概率输入的配方也回退原生随机；NC 输入不触发回退。关闭后旧余量保留，不能用其他配方消耗。

余量记录、设置、已付任务和待输出资源同时写入世界 NBT 与拆下的控制器物品；重新加载后等待 AIC 重新连接，不沿用持久化的旧连接标记。

### 粒子捕获模块

配方池为 RecipeMaps.beamcrafterRecipes（GTNH 中文名称为束流合成器）。MTAICParticleCaptureModule.speed() 为 64，energyNumerator/energyDenominator 为 4/1。每批周期 max(1, ceil(配方 mDuration / 64))，耗电为配方 mEUt × mDuration × 实际并行 × 4 EU，使用共用 BigInteger 预付机制。这里的时长是配方注册值，不使用原束流合成器按粒子吸收量推进的运行时进度。

本模块只绕过 BEAMCRAFTER_METADATA 中 A／B 束流的粒子种类和数量，不需要束流输入仓、不等待粒子缓存。原生 RecipeMap 的真实 mInputs／mFluidInputs 继续参与匹配、并行限制和扣料；作为普通原料列出的未知粒子等物品仍要提供。全部物品／流体输出及原生概率保持不变，不启用相分离模块的期望结算。

共用基类 permitsMetadata() 默认仍只接受原先的被动 metadata；只有粒子捕获子类额外接受 BEAMCRAFTER_METADATA。未放开其他工业模块的特殊条件检查，也未改写、复制或移除全局束流配方。原生 NEI 页面仍显示粒子提示，模块 tooltip 说明本模块跳过束流。

普通材料 → 原生配方输出的任务沿用输出保护、失败退料退电、堵塞缓存及世界／控制器物品持久化。实际并行上限仍为 Integer.MAX_VALUE。

## 配方条件与事务边界

保留原生 RecipeMap 后端查找与 GTRecipe.maxParallelCalculatedByInputs/consumeInput，不把原料账单改成简单物品名称匹配。NBT、矿辞、NC 工具和四种概率规则沿用原生。

显式检查原生电压、洁净室、低重力和特殊槽物品。仅接受已知环境／配方描述 metadata；未知条件、温度／机壳等尚无适配的要求、需空输出配方均拒绝。重型离心等特殊 metadata 当前也拒绝，不假装支持对应能力。普通模压配方保留原后端；含改名／信用模具的输入组在查询之前拒绝，以免原后端预览时改写模具 NBT；其他不可缓存动态模压配方同样拒绝。

开工顺序：原生匹配 → 条件／并行／输出保护 → 完整产物与 EU 计算 → 扣无线 EU → 原生扣料 → finishInputSession 逐仓执行 endRecipeProcessing 真实 ME 提取 → 建立任务、提交余量和机制。失败先关闭全部提取会话，再恢复本地输入快照、退还实际提取的 ME 材料及预付 EU；网络退不回的材料保存在待输出缓存。逐仓收尾保证一个仓室异常时其余仓室仍得到关闭机会。

runMachine() 屏蔽原生加工调度，避免自定义任务重复开启 ME 会话；结构与停机仍沿用原生 onPostTick()。syncNativeProgress() 同步原生进度字段和活动状态；syncNativeOutputs() 使用 GT 拆分方法填写原生产物数组。实际交付仍由 running／pending 账本负责，原生 runMachine 不重复发放产物。等待 mStartUpCheck 完成后才允许开始加工，重新开启机器会清空配方搜索冷却。完成批次更新 mLastWorkingTick 与 recipesDone。输出保护保留原生概率 getter，避免零概率输出占用空间。

复用 AssemblyMETransaction 与现有 MixinMEHatch_AssemblyTransaction，未改第三方代码。输出每种资源每 tick 最多四个 int 分块，只扣除实际交付量，避免一次展开 INT 个 ItemStack。

## 制造配方

四条均为 UIV 研究／装配电压，研究 1A、总计算量 16777216、每秒 8192、装配 180 秒。具体代码为 MTAssemblyModuleRecipes.industrial()。

共用部件：代表控制器 ×4、UIV 机壳 ×4、UIV 电路 ×16、无尽框架 ×8、无尽致密板 ×8、UIV 超导十六倍导线 ×8；突变活性焊料 9216 L、无尽熔体 9216 L、润滑油 64000 L。材料的实际身份以 Materials 与部件枚举为准。

| 模块 | 研究对象／代表控制器 | 专用部件 |
| --- | --- | --- |
| 精密成形 | IV 卷板机 | UIV 机械臂 ×8、UIV 马达 ×8 |
| 连续化工 | 大型化学反应釜 | UIV 泵 ×16、UIV 场发生器 ×4 |
| 相分离 | IV 离心机 | UIV 马达 ×8、UIV 传感器 ×8 |
| 粒子捕获 | 束流合成器 | UIV 场发生器 ×8、UIV 发射器 ×8 |

## 验证记录

2026-12-13 原生 GUI 纠正：经自动审核授权，使用本地 gradlew.bat 与 D:\gradle_cache 现有缓存，离线执行 spotlessApply compileJava，BUILD SUCCESSFUL，耗时 1 分 15 秒。模块按钮改用 createRightPanelGapRow，位于下方灰色栏；删除工业 GUI 的终端与尺寸覆写，产物通过 GT ParallelHelper 拆分并使用原生输出控件。软关机完成当前配方，stopMachine 清除任务。对照本地 FOG 与 ParallelHelper 源码确认 int 并行和 long 总产物的区别。未进行游戏内复测。以下较早记录描述当时实现，已由本次修正替代。

2026-12-13 状态／GUI 修复：经自动审核授权，使用仓库本地 gradlew.bat 与 D:\gradle_cache 现有缓存，离线执行 spotlessApply compileJava，BUILD SUCCESSFUL，耗时 1 分 16 秒；git diff --check 通过。恢复原生进度文字，新增 long 产物行与精确数量悬浮提示；区分加工／暂停／待输出标题、配方电压上限／本批预付／批次平均功率；模块设置横排移至终端提示图标左侧。保留原有配方计费和 INT 并行上限，输出仍为 long 缓存及 int 分块交付。未运行 tools 验证程序或游戏内复测。

2026-12-12：经自动审核授权，使用仓库自带 gradlew.bat 和 D:\gradle_cache 现有缓存，离线执行 spotlessApply compileJava，BUILD SUCCESSFUL，耗时 2 分 4 秒。未复制 Gradle home 或 wrapper，未运行 tools 下的验证程序。

git diff --check 通过；45 个新增中英文语言键及占位符已核对一致。编译输出仍有项目既有的过时 API、未检查操作和 Gradle 弃用提示。

2026-12-12 粒子捕获模块增量验证：经自动审核授权，再次使用仓库自带 gradlew.bat 与 D:\gradle_cache 现有缓存，离线执行 spotlessApply compileJava，BUILD SUCCESSFUL，耗时 1 分 20 秒。新增 6 个中英文语言键均各出现一次，git diff --check 通过。未运行 tools 验证程序；尚未实机验证无束流加工与 ME 交互。

尚未进行游戏内 GUI 点击、真实 ME 提取失败、结构连接或长期生产实测；编译成功不代表这些交互和运行路径已经实机验证。

2026-12-12 界面／Waila／事务修复：经自动审核授权，使用本地 gradlew.bat 和 D:\gradle_cache 现有缓存离线执行 spotlessApply compileJava，BUILD SUCCESSFUL，耗时 47 秒。41 个相关中英文键及占位符一致，git diff --check 通过。审查覆盖四个模块；修复重复状态行、不可读的大额耗电、Waila 缺失产物与进度、相分离开关状态滞后、原生重复调度、启动检查前加工和异常回滚顺序。未进行游戏内复测。
