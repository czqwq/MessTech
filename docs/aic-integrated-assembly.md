# AIC 集成装配模块

## 实现入口

- `common/machine/AIC/MTAICAssemblyModule.java` 控制器、工作流、无线预付、封装事务与存档。
- `common/machine/AIC/MTAICAssemblyGui.java` BoxPlusPlus 式多页编辑器、工序详情与结构封装面板。
- `common/machine/AIC/assembly/AssemblyMachineCatalog.java` 原生控制器与 StructureLib 材料读取。
- `common/machine/AIC/assembly/AssemblyWorkflow.java` 原生配方身份、顺序编译、概率产物与总能耗。
- `common/machine/AIC/assembly/AssemblyResources.java` long 物品／流体账本。
- `common/machine/AIC/assembly/AssemblySettlement.java` 全流程资源汇总、最终净额抵扣与电路矿辞抵扣。
- `common/machine/AIC/assembly/AssemblyStructureCapture.java` 原生 construct 片段捕获与坐标去重。
- `common/machine/AIC/assembly/AssemblyRecipeConditions.java` 结构等级、特殊物品、metadata 与运行环境检查。
- `common/nei/AssemblyStructureNEIHandler.java` 与真实封装共用账单的 NEI 材料页。
- `common/nei/AssemblyRecipeImport.java` 参考 BoxPlusPlus 的 NEI 覆盖按钮导入入口。
- `common/machine/hatch/MTProcessingModuleHatch.java` 加工模块仓。
- `common/machine/hatch/MTAssemblyUplinkHatch.java` AE 合成提供者与持久化收料／加工／回网缓存。
- `common/items/MTItemProcessingModule.java` 普通支付结构资产的模块与调试加工模块变体。
- `common/items/MTItemAssemblyPattern.java` AE 虚拟／实体样板及其 long 数量解码器。
- `common/machine/AIC/assembly/AssemblyBusInputs.java` 独立缓冲区的精确匹配、并行与物理扣料。
- `common/machine/AIC/assembly/AssemblyPatternEncoding.java` Box 式物品／流体序号选择与实体编码。
- `common/machine/AIC/assembly/AssemblyWorkflowTransfer.java` 有体积限制的剪贴板流程交换与原生配方复验。
- `common/machine/AIC/assembly/AssemblyStoredMaterials.java` Waila 资源明细，跨队列总量使用 BigInteger。
- `common/recipe/MTAssemblyModuleRecipes.java` 新物品、仓室、控制器的组装机配方。

以上相对路径均在 `src/main/java/com/MessTech/` 下。

## 参考来源与命名

本地当前 GT5U 源码实际在 `tmp/GT5-Unofficial-5.09.54.264/`。

TST 参考为 `tmp/docs/bottled-chaos/05-structure-modules.md`、`09-identification.md`、
`12-data-tables.md` 与 `tmp/Twist-Space-Technology-Mod-main/` 中的
`BottledChaosStructureCatalog`、`BottledChaosStructurePackaging`、`BottledChaosModuleStacking`。
其结构资产快照、隔离副本扣料／拆回与堆叠速度被用于本实现。

BoxPlusPlus 参考为 `tmp/BoxPlusPlus-master/` 中的 `BoxRoutings`、`BoxRecipe` 与 `ItemContainer`。
当前流程先汇总全部工序，再结算净投入／净产物；已接收的旧任务保留旧的顺序账本。第一版流程保留原有概率产物取整边界。第二版流程采用 TST
`BottledChaosRecipeSupport.probabilityBatch` 的概率分母最小公倍数方式，覆盖四种概率数组。

本实现把结构封装产物命名为“加工模块”，安装仓命名为“加工模块仓”。每个流程保存在控制器的列表中，
保存发布操作承担路线选择功能。原 TST 的固定路线凭证 tag 授权系统由自定义工作流替代。
图标为新绘制的像素图。控制器外观与结构复用现有 AIC 神锻模块。

## 玩家操作

1. 在 AIC 模块位置放置集成装配模块，按照现有神锻模块的 7×7×13 结构建造。
   前端 B 区至少放一个加工模块仓；收发接口可用集成装配上行仓室，或使用常规输入与输出总线／仓室。两种接口可共存。
2. 普通模式：制作空加工模块。打开控制器“结构封装”工作区，载体槽放空加工模块，控制器槽放目标机器控制器。
3. 选结构档位与套数，右侧列出完整账单。控制器槽也参与材料支付。
   将结构材料放到材料槽，较大数量可放在物品磁盘里。封装先算出槽位余量、缺料清单和成品。
   普通 AE 盘在物品副本上完成变更并核对最终库存。MessTech 无限物品盘和矿物盘由
   `MTDiskTransaction` 按 UUID 一次校验全部数量、分区与类型上限，再统一提交。拆回使用同一逻辑。
4. 把封装产物装入加工模块仓。加工模块的结构套数存在 NBT，物理物品仅占一个槽。
5. 默认先进入加工主页。点击“集成装配工作区”进入编辑器，“选择加工流程”打开 120 个流程的滚动列表。编辑页左侧按机器图标逐行列出工序，
   每行有详情、按住 Shift 删除、上移与下移按钮，末尾的“＋”打开导入页。
   在 NEI 配方页点击向下箭头覆盖按钮，服务器按原生配方指纹查找已安装的加工模块，优先选条件合格者。
   导入页左侧预览机器图标与名称，右侧用连续的纵向清单显示输入／输出物品与流体，使用原生滚动条。
   数量以 long 核算并单独显示，悬停可查看完整名称、数量与概率；NC 和催化剂不列入投料；输入次数后预览实际概率整批次数。
   检查温度、玻璃与专用机壳的要求，再点“确认加入工序”：服务器编译成功才保存并关闭导入页，返回主流程。
   条件或数量不合法时留在导入页显示错误。也可用模块编号、产物筛选与配方翻页浏览。
6. 工序详情页上方逐行显示全部投入与产物，下方显示机器、原生功率／耗时和可编辑的执行次数。
   “保存工序并返回”先编译副本再修改原流程。主页面右侧提供全工序 ×2／÷2 和“计算最终配方”。
   最终配方页左侧列净投入，右侧列净产物，下方显示总 EU、原生总工时、实际装配周期、工序／执行次数、
   以及所需加工模块的安装情况；确认后“保存并发布至 AE”。
7. AE 线缆连接上行仓正面。终端直接显示流程最终产物的合成入口。
   AE 合成 CPU 推送物品和流体到上行仓，控制器根据已收料批数、输出 long 容量和无线电量选择并行。
8. “撤回发布”隐藏合成入口并保留编辑内容。“退回原料”把尚未开始的任务材料转入回网缓存。
   已预付并开始的任务继续保存其产物与剩余时间。
9. 拆回加工模块时，载体槽放已封装模块，磁盘槽放有足够空间的物品磁盘。
   拆回使用封装时的账单快照，原生结构后来发生变化也能返还原付材料。
10. 主界面“结构与连接诊断”打开诊断面板，其中分别显示 AIC 连接、模块成型、启停状态与两种专用仓室的数量。
    面板内的“检查结构”立即调用原生 `checkStructure(true, base)`，并显示同步的原生结构错误和具体错误坐标。
11. 对目标控制器按 NEI 用途键，或对加工模块按 NEI 配方键，打开“加工模块 · 结构封装”。
    左下按钮切换结构档位，右键每次切换 16 档。右下按钮翻阅材料页，每页 40 项。
    悬停材料显示每套真实数量。NEI 展示加工模块带 `display` 标记，安装与拆回都会拒绝它。
12. 调试模式：从创造栏取“调试加工模块”，在同一封装界面使用。此模块可引用任意已注册且有配方池的
    GT 机器，不构造或收费原多方块结构，封装账单只有目标控制器。导入该模块对应的配方时，温度、洁净室、
    低重力、玻璃／机壳等级、特殊值与未知 metadata 条件均跳过；普通加工模块规则不变。调试模块仍按原生
    配方池选择配方，并要求配方启用、正 EU/t 与时长、概率字段有效。拆回只退还已记录的控制器。

加工主页为 420×304，其余编辑／配置页为 360×250；使用浅蓝紫背景、像素斜边按钮、固定页头与右上角关闭按钮，子页另有左上角返回。
主流程、流程选择、工序详情、导入、最终配方、结构封装、诊断和电压设置均沿用这一框架。
流程和资源使用 MUI2 `ListWidget` 原生滚动列表，不再把程序与净账本平摊成三栏长文本。
物品图标统一使用 `GuiDraw.drawItem` 的原生绘制路径并清空计数；真实 long 数量独立于 `ItemStack.stackSize`。
流体同步自身的 `FluidStack` NBT，使用 `drawFluidTexture` 绘制，避免 GT 合成展示物品的内嵌数量与额外渲染。
每次图标绘制前后恢复白色，图标不继承按钮主题染色。结构封装页右侧的账单也采用图标清单。
同一份净账本驱动多个列表时串联 MUI 的单一变更监听器，确保投入、产物和模块需求同步刷新。

## 数值与计算约定

所有数值均有实现常量或公式。

| 项目 | 实现依据 |
| --- | --- |
| 120 个流程 | `MTAICAssemblyModule.WORKFLOW_COUNT` |
| 每流程最多 256 道工序 | `AssemblyWorkflow.MAX_STEPS`，用于控制编辑与存档体积 |
| 每加工模块仓 36 槽 | `MTProcessingModuleHatch` 构造器 |
| 每上行仓最多 120 种排队流程快照 | `MTAssemblyUplinkHatch.pushPattern` |
| 每批最多 INT 并行 | 上行仓 `onPostTick` 与总线 `advanceBus` 均限制到 `Integer.MAX_VALUE`，最终资源数量仍为 long |
| 基础 100 tick 周期 | `MTAssemblyUplinkHatch.CYCLE_TICKS`，参考 TST 默认最低加工时间 5 秒 |
| 堆叠速度 | `MTAICAssemblyModule.speed`，1、3、6、10、15、21、28、36 套对应 1～8 倍，之后每 8 套加一倍 |
| 流程周期 | `cycleTicks`，100 除以非神锻工序中最低的堆叠速度（纯神锻为 1，神锻堆叠已计入组合折算），向下取整，至少 1 tick |
| 无线能耗 | 普通工序按原生 EU/t × 时长，动态工序按下文来源参数折算。按实际工序次数累加并向上取整，再乘本批并行，使用 `BigInteger` |
| 电压设置 | 单步原生配方电压上限，使用继承的 `getProcessingVoltage`，默认值沿用 AIC 基类 |
| 物品／流体数量 | 正 long，逐次 `Math.addExact`／`Math.multiplyExact`，溢出拒绝提交 |
| 概率整批 | `AssemblyWorkflow.probabilityBatch`，对四种 chance 数组的 `10000 / gcd(10000, chance)` 求最小公倍数 |
| 新流程次数 | `effectiveOperations` 把用户请求次数向上补齐到完整概率批次，投入、产物和电量全部使用补齐后的次数 |
| 旧流程 | 无 version 标签的存档按版本 1 读取，保留旧的概率产物取整方式 |
| 概率输入与产物 | 原生数量 × 完整工序次数 × chance / 10000，以 `BigInteger` 中间值计算，最后精确转换为 long |

当前可编辑流程按照 BoxPlusPlus `buildRecipe` 汇总全部输入与输出，再全量抵扣同种物品与流体。
抵扣不受工序先后顺序限制；输入 10 A、输出 4 A，最终只需要 6 A；两边各 4 A 则 A 从两边删除。
`AssemblySettlement` 用 BigInteger 累加数量×次数×概率，取整后抵扣，仅最终非零差额转换为 long，
不会先夹到 int，也不会因为两边的中间总量都超过 long 而在可抵扣前溢出。
精确身份优先抵扣；电路另按 GT 矿辞等价匹配，但要求 NBT 相等，其他物品和流体仍保持精确 NBT。
当前可编辑流程不把 NC 工具／电路、消耗概率为 0 的投入、特殊槽物品或 QFT 催化剂加入净账本。
化工厂催化剂按原生 `MTEChemicalPlant.isCatalyst` 判断并剔除，参考 BoxPlusPlus `BoxRoutings`。
被剔除的槽位只在核算副本中置空，并把对应输入 chance 清零；原生配方指纹与模式选择保持原样。
物品按物品、meta、NBT 匹配，流体按 AE 流体身份匹配。真实消耗的概率输入和最终副产物照常核算。
流程保存 `omitReusableInputs` 与 `netSettlement` 策略。控制器加载旧流程时采用剔除与净结算规则；上行仓已经接收的旧任务保留旧账本，
不会因为这次规则变化丢失已交原料、返还物或预付产物。

基础周期与堆叠门槛参考 TST，其余新增容量与获取配方为 MessTech 的实现选择。

## AE 与存档一致性

AE 只负责提供已发布流程的一份净投入。上行仓检查实际收到的物品／流体与已发布快照完全相等，
并按工作流快照聚合计数。控制器扣足整批无线电量后，才把排队材料转为付费中的产物状态。

任务存于接收它的上行仓，编辑控制器里的流程不会重写旧任务。原生配方失效时，队列保留支付材料快照，
可以退回原料。正在加工的产物已经预付，继续按剩余时间恢复。
上行仓在未成型、未连接 AIC 或停机时暂停倒计时。

待回网产物保留到 AE 接受，部分接受只扣实际接受的数量。物品与流体通过各自的 AE monitor 输出。
虚拟样板有实际 `ICraftingPatternItem` 解码器，因此 AE CPU 可以在重载后读取相同样板身份。
控制器的流程与封装工作区、上行仓的队列／加工／待回网状态同时写入方块存档和掉落物 NBT。

## 原生结构读取与配方条件

原生 `construct` 在隔离控制器上运行。`MixinMTEEnhancedMultiBlockBase_AssemblyCapture` 仅在线程局部捕获
正在生效时拦截该控制器的 `buildPiece`，记录片段名、原生触发物品与三个偏移，然后阻止实际放置／生成提示。
`finally` 必定清理捕获。正常建造时完全走原机代码。

材料统计遍历所有捕获片段，按相对坐标覆盖重叠位置，支持原机的多片段与重复构造。
档位范围扩展为 1～256，原生构造器自己的上下限仍然生效。材料与原生 coil/glass/casing 子通道共用同一个触发值。
结构账单对可替代材料组使用集合比较，位置次序不同但候选相同的同类部件会合并成一个一致选项；NEI 与封装页均可查看和切换可选材料，封装后选择写入模块 NBT 并与实际扣料账单逐项复验。结构档位仍只由原机 `construct` 决定，材料子通道独立探测，不能用 GUI 提升原生结构档位。

纯专用仓室只接受对应原生 predicate 能验证的已注册仓室。融合机能源仓替代结构机壳并按原生 `capableStartupCanonical()` 限制 `FUSION_THRESHOLD`。生物培养类结构以专用放射仓满足可调的 Sievert 条件。大型化学反应釜收取 24 个化学惰性机械方块、1 个 PTFE 管道方块、1 个线圈与控制器。

多方块控制器需命中 `AssemblyMachineCatalog.MULTIBLOCK_WHITELIST` 的完整类名，才会出现在封装用途中或进入封装槽；白名单内的标准单片结构仍自动读取原生 `construct`。电动聚爆压缩机（GT5U 新版）已加入白名单。未列入的第三方多方块控制器不再因实现 `RecipeMapWorkable` 而自动获得结构封装资格。电力单方块机器与净化水厂沿用各自的专用识别规则，调试模块也受控制器资格限制。

大型化学反应釜走显式材料账单，收取控制器、24 个化学惰性机械方块、1 个 PTFE 管道方块，以及由封装档位选出的 1 个线圈。线圈档位取 StructureLib 提示物的 `profile - 1`，有效档位为 1 至 `HeatingCoilLevel.getMaxTier() + 1`。该特例避免普通结构扫描把四个可接受线圈位置误算成多个线圈。

旧版加工模块按旧账单兼容解析；若无法与其保存的资产清单完全一致，会被运行时拒绝并提示拆回后重封。所有拆回仍从模块内的原始资产快照退款，不按当前版本重新计算账单。

| 条件 | 判断来源与行为 |
| --- | --- |
| 线圈温度 | 支付材料中的 `IHeatingCoil.getCoilHeat`，对照 COIL_HEAT 与对应热加工池的 mSpecialValue |
| 玻璃 | `GlassTier.getGlassBlockTier`，取结构玻璃最低等级，对照 GLASS |
| 化工厂机壳 | 原生材料档位映射，对照 CHEMPLANT_CASING_TIER 与化工厂 mSpecialValue |
| 精密装配机 | `MTEPreciseAssembler.getCasingBlockTier` + 1，对照原生需求 |
| 燃料精炼厂 | `MTENaquadahFuelRefinery.fieldCoilTierConverter`，对照 NFR_COIL_TIER 与原生需求 |
| 压缩 | HIP 为 1，黑洞压缩机为 2，对照 COMPRESSION_TIER |
| 重型离心 | 工业离心机对 CentrifugeRecipeKey 的原生拒绝规则 |
| NC／催化剂 | 零数量、输入 chance=0、化工厂催化剂、ItemStack 特殊槽与 QFT_CATALYST 不进入新流程物料账本；原生身份仍保留 |
| QFT 产物 | 按原机 `getBaseOutputChance` 同比例分配物品和流体的基础概率，参考 TST 对 QFT 的预处理 |
| 龙之研究聚变机壳 | DEFC_CASING_TIER，对照支付的原生机壳档位 |
| 洁净室 | 开工／AE 发布时检查集成装配模块的 ICleanroomReceiver，洁净室有效且洁净度为 10000 |
| 低重力 | 开工／AE 发布时调用 MTEBasicMachine.isValidForLowGravity，检查模块真实维度 |

条件、四种概率数组和原生物品／流体槽位顺序写入配方指纹，避免同种原料换序后对应概率混淆。
旧流程保留兼容指纹，排队材料快照继续独立保存；旧任务按保存时的催化剂借入／返还策略继续核算。
未知 metadata、非 ItemStack 特殊槽，以及尚未适配的特殊数值保持拒绝，NEI 可查看条件说明；标准加工模块仓也会拒绝账单已失效的封装件，仍允许通过封装工作区投入拆回。
### 封装宿主、可变部件和运行维护

- 净化水厂可单独封装。按 `BottledChaosMachineConfiguration` 取单份水厂封装数量的最大值，每份普通净化单元封装分别与它比较。数量超限的封装不贡献速度。
  `AssemblyPurification` 把 1～3 级的基础成功率乘入物品与流体产物概率，再按工作流的概率整批规则结算。一级滤网按原机的独立损耗率处理。
  不计额外增益或失败时随机回流的降级水。4～8 级需要运行中的控制条件，当前拒绝导入，调试模块也遵循此限制。
  旧上行任务的投入或产物与新账单不一致时，可以退款，不能与新任务合并。
- 离心中枢-2737 需要 8 个转子仓和每档 2 个有效转子。选中规格优先，其余位置接受不同合金与规格。封装槽优先，再读存储盘。一次封装多套时，每套的物品与 NBT 清单相同。`AssemblyParts.score` 逐个按采掘等级乘规格权重向下取整。普通模式消耗煤油，可用生物催化推进液增益。重型要求至少 3 档且有增益液。每秒消耗每配方等级 10 L，最低 10 L，启动检查 5 秒储量。
- 电弧炉限定原生电弧炉池。选定电极种类后可用剩余耐久大于零的旧电极，工作流按种类匹配。参考 GT5U `MTEIndustrialArcFurnace.applyRecipe/outputAfterRecipe` 与 `ArcFurnaceElectrode`，按工序实际操作数与本批数量计算并行和批次磨损，部分批次概率取整，YBCO 叠加原生超频次数。无限电极完成后并行翻倍，纳米电极可从总线消耗对应粉末抵消损耗或修复。
- 每份同配置封装都参与加工，封装内各套电极同步磨损、修复和消耗粉末。开工时按配置记录参与套数。最后一个 tick 重新清点模块仓，套数增减或缺少电极时保留产物。恢复相同配置和套数即可继续。旧存档的在途任务没有套数记录，沿用旧的配置存在性检查。耗尽后从实物账单移除电极，剩余结构仍能拆回。弧炉点火和熄弧阶段由 AIC 的加工周期接管。
- 神锻主机档位 1～3 为一环，依次保留 SEFCP、TCT、GGEBE。4～6 为二环，依次排除 SEFCP、TCT、GGEBE。7 为三环。按原生前置、分支和环数遍历升级树，收取引力子碎片和额外材料。相同配置的主机可合计，每台提供 8、12、16 个位置。一种主机配置的总容量必须覆盖所有普通神锻模块。模块账单扣除与主机共享的 17 个支撑和 21 个绕组方块。
- `AssemblyGodforge` 按 START、FDIM、GPCI、EE 绑定熔炼、熔融、等离子和奇异模块。使用原生最大燃料系数、半满电池与 `GodforgeMath` 计算热量、并行、速度和折扣，比较可行的堆叠组合。燃料为 `Materials.MHDCSM` 熔体，每 100 个运行 tick 收取一次。原生奇异池是展示配方，封装采用项目 `AICExoticRecipes` 的真实配方。
- `AssemblyMachineAdapter` 只在加载 TwistSpaceTechnology 后启用 `TSTAssemblyAdapter`。构建仅引用 0.8.0 dev 的非传递 compileOnly 依赖。30 个控制器分支参照 TST 源码 264f17e1 的 `BottledChaosMachineParameters`。新版 MegaDigester 两个配置按需读取。模块化机器使用 AIC 的并行上限与默认速度、能耗。奇迹之门每轮按安装数量扣临界光子，Swelegfyr 二档须交升级芯片，运行消耗炽焱。
- `AssemblyRun` 在启动时按处理电压、结构、安装数量和可用输入计算耗电。按 TST 的无线来源折算并行、超频、热量和速度，保留 AIC 周期和整批无线预付。总线和上行仓共用 `AssemblyUpkeep`。同来源同流体同周期取最高费率，预留只检查，首次推进和周期届满时扣费。缺料暂停，停机和等待输出不计时。维护输入走普通输入总线和输入仓，包括库存式 ME 仓，不占用 AE 样板净投入。已付周期、运行需求和待结算磨损随机器及上行仓保存。


## 未成型与连接提示的排查记录

2026-12-05 读取本地 `run/client/saves/新的世界` 的已保存方块状态。
AIC 位于 `(38,20,-1630)`，`mActive=1`、`mMaxProgresstime=20`。
集成装配模块位于 `(37,31,-1588)`，`AICModuleConnected=1`。
该存档没有放置 ID 32487 的加工模块仓和 ID 32488 的集成装配上行仓室。
模块自身的成型检查要求两种仓室，因此 AIC 连接成立仍会因模块结构不完整而停止。
第一版标题用 `ready()` 合并判断三个状态，导致显示“等待 AIC 连接或结构成型”。本次改为独立状态与诊断。

实际客户端启动确认结构捕获 mixin 成功加载，诊断页显示“已连接 AIC、未成型、已停机”，并列出两种缺失仓室。
发现并修正诊断文字的字面量换行符；配方条件界面改为玩家可读名称与要求／能力对照，不再打印 metadata Java 对象。
此后的 BoxPlusPlus 风格导入窗口、NEI 覆盖入口、材料页与网络加工仍需验证。编译检查不能代替运行验证。
准备重启验证新版导入窗口时，界面工具检测到用户按物理 Esc 停止操作，因此未继续保存退出或重启客户端。
最终 `gradlew --gradle-user-home D:\gradle_cache spotlessApply compileJava` 成功；`git diff --check` 无空白错误。

## 2026-12-05 全页面布局调整

上一版将旧三栏编辑器替换为统一的 560×360 多页布局：主流程使用带机器图标的工序行，
详情和导入页使用投入／产物纵向清单，最终配方页使用左右净投入／净产物列表，封装材料也使用图标列表。
所有子页有返回和关闭按钮。服务器成功编译并追加工序后关闭导入页；失败时留在导入页显示原因。
工序次数修改先校验副本，保存后返回；主页面新增全流程 ×2／÷2。
过长的总能耗／工时保持单行并提供悬停全文；资源数量仍使用 long，统计能耗与总工时使用 BigInteger。

客户端目视与交互验证未完成：自动审批拒绝了用于定位 Minecraft 的窗口列表读取，原因是可能暴露其他个人窗口信息。
此处的源码检查和编译结果不代表实际游戏画面或交互已通过。


## 2026-12-05 紧凑布局与详情页同步修复

- 当前所有页为 360×250，资源图标 16 像素；保留纵向列表与独立页面，给截图中的 NEI 两侧清单留空间。
  页面使用原字号重新排版，没有把整个界面缩放成小字。数量使用 K／M／G 等缩写，悬停显示完整 long 数量。
- “工序详情”先由服务器完成工序选择，再在主面板发 `openStepDetails` 客户端动作。
  客户端调用 `PanelSyncHandler.openPanel()`，走 `SYNC_NOTIFY_OPEN → SYNC_OPEN` 原生握手，避免只在服务器
  建好子面板后直接发送子面板数据。MUI2 当前实现的直接服务器 `openPanel()` 本身不发送打开通知。
- 展示文本清除 `\r`，保留 `\n`，避免 Windows `%n` 的回车符显示为缺字方框。
- NC／催化剂的剔除用于工序预览、最终净账本和 AE 样板，不只是隐藏图标。
  原生四种概率数组的普通消耗与产物概率继续生效；不修改全局原生配方对象。

本次验证：`gradlew --gradle-user-home D:\gradle_cache spotlessApply compileJava` 成功，
中英文语言键及数值占位符检查通过。尚未在重启后的客户端复测新页面与详情页打开行为。


## BoxPlusPlus 配方匹配／最终结算对照

参考 `tmp/BoxPlusPlus-master/src/main/java/com/silvermoon/boxplusplus/`，以下区分已补齐、架构差异和未实现适配器。

| 对照项 | BoxPlusPlus 源码 | 当前集成装配模块 |
| --- | --- | --- |
| 全工序汇总后抵扣 | `GTMachineBox.buildRecipe` + `BoxRecipe.ItemOnBox/FluidOnBox` | 已补齐：`AssemblySettlement` 同时用于最终页面、AE 样板、收料与执行快照 |
| 合并同类槽位、概率后取整 | `ItemContainer.addItemStack/getItemStack` | BigInteger 汇总概率分子再取整；版本 1 保留原槽位取整边界；版本 2 先补齐完整概率批次 |
| 中间量及最终数量 | `ItemContainer` 最后夹到 Int.MAX-1，`FluidContainer` 使用 int | 不照搬 int 上限，抵扣后的最终物品／流体均为 long，超 long 明确拒绝 |
| 等价电路抵扣 | `BoxRecipe.ItemOnBox` 的 `item.Circuit` 与 GT 统一化分支 | 已补齐：优先精确抵扣，再识别 circuit 矿辞；不会跨 NBT 抵扣 |
| 物品与流体 NBT | `ItemOnBox` 普遍忽略物品 NBT，`FluidOnBox` 按未本地化名抵扣 | 有意保持更严格：不抹掉研究数据、编程数据与带 NBT 流体的身份 |
| NC／催化剂 | `BoxRoutings.checkRouting` 的化工厂分支 + 最终零数量剔除 | 上一轮已补齐 NC、chance=0、化工厂／特殊槽／QFT 催化剂剔除 |
| 整体 ÷2 | `GTMachineBox.halveRecipe` 遇到任意奇数直接失败 | 本轮补齐，整条流程保持原样并显示原因，不再向下取整 |
| 导入匹配入口 | `BoxRoutings.checkRouting` 扫描机器实物／输入仓并 `findRecipeQuery` | 架构差异：NEI 选定原生配方，服务器用含条件和槽序的指纹查回；模式由配方池记录，无需实物模式选择电路 |
| 指定矿辞实物作为配方输入 | `checkRouting` 将相符输入替换为仓内实际物品 | 尚未移植实物输入仓／替代品选择器；AE 样板仍要求所选原生输入，新增的电路矿辞匹配用于流程内部抵扣 |
| 非标准匹配适配器 | 极限合成台、工作台、装配线数据棒、复制机数据球、烙印与 `IBoxable.getRealRecipeMap` 分支 | 尚未按 Box 专门适配；不能把有普通 GT RecipeMap 等同于已有这些特殊导入器 |
| 机器特供与平衡数值 | 神锻 75%／4 倍时长、部件装配线 ÷16、QFT 流体除法，`buildRecipe` 时长曲线及电压求和 | 未照搬：沿用当前 AIC/TST 的基础周期、堆叠加速、运行计划耗电、原生 QFT 基础概率与最大单步电压 |
| 选择部分产物导出实体 AE 样板 | `makeAE2Pattern`、`RecipeToAE2ItemPattern`、`transOutputsToAE2Stuff` | 已补齐实体编码与物品／流体独立序号选择；采用现有 long 样板解码器，上行仓使用同一流程的筛选声明 |
| 零净投入流程 | Box 可直接开工，无需派发 AE 处理样板 | 总线加工支持，仍按完整流程扣除无线 EU；AE 样板继续拒绝空净投入，见下文 |

本地 AE2 的 `CraftingCPUCluster` 派发处理样板时把 `found` 初始化为 false，只在遍历并提取输入时置为 true。
因此把样板改成空输入数组并不能让该版本 AE 自动派发；不以额外保留循环材料来伪装“已完成抵扣”。
这种流程仍可继续追加有净消耗的工序。没有净产物的中间流程也允许继续编辑，但不能发布。
手动发布、自动样板发布和接单均拒绝空净投入／空净产物，避免旧的已发布程序迁移后生成无效 AE 样板；
自动发布也检查样板解码结果不为 null 后才交给 AE。
旧任务快照没有 `netSettlement` 标签时继续采用旧顺序账本，保持已接收材料／许诺产物不变。
新策略仅迁移控制器里的可编辑程序，缓存键和所有编辑副本同时包含该策略。

本轮验证：`gradlew --gradle-user-home D:\gradle_cache spotlessApply compileJava` 成功；
`git diff --check` 通过。尚未进行游戏内抵扣、AE 派发和旧排队任务恢复的实测。


## 2026-12-06：加工主页、Waila 与总线／样板编码

### 两条加工路径

原上行仓的 `ICraftingProvider`、120 种任务快照、准确收料和原路退料继续保留。
新增路径使用控制器中选定的一个工作流，不要求其已发布；在“加工与总线”页设置流程编号、最大并行。
安装常规输入与输出接口后默认自动加工，不另设开关；最大并行默认 Int.MAX，实际批数同时受存料、long 输出容量和无线电量限制。
不取消原上行仓接单，两条路径可并行运行，但运行／待输出账本彼此独立。

前端 B 区接受输入总线、流体输入仓、输出总线、流体输出仓和 `IDualInputHatch`。
CRIB／双输入仓按每个 `IDualInputInventory` 分组，不把不同样板的材料拼在一起。
普通输入总线／仓室沿用 GT 的合并读取与 ME 去重。开始工作前先完成全量匹配、计算真实并行并预付 EU；
原生 ME 输入还必须完成 `startRecipeProcessing/endRecipeProcessing` 的延后提取，成功后才保存产物与周期。
原生 ME 提取失败时不生成产物，恢复本地栈并退回本批无线 EU。`AssemblyMETransaction` 通过 ME 输入仓／总线的提取调用记录实际扣料量，失败时退回原网络；网络拒收的余量转入持久化的 `assemblyBusPending`，通过输出总线／仓室退料。
自有库存式 ME 总线、输入仓在返回数量校验前登记实际提取量，包括部分成功的提取。通过输入总线取样板编码时也开启同一事务。

产物保存在 `assemblyBusRunning`／`assemblyBusPending`，时间、批数、流程名、已付电量也入 NBT。
停机、AIC 断连或结构失效暂停计时；总线与上行仓共用机器的原生启停开关。
输出用开启保护的 `ItemEjectionHelper`／`addOutputPartial(..., true)`，每个资源每 tick 最多尝试 4 个 int 分块；
仅扣除实际送出的数量，剩余 long 数量保留。待输出账本未清空前不开始下一批，不使用会丢弃剩余物品的批量输出方法。
完整抵扣后无净投入的流程可在总线路径运行，但仍要求非空净产物、对应模块、环境与运行计划耗电。

### 真实加工进度和材料明细

`0t / 0t` 原因为任务使用独立的上行仓队列，而 GT 原生 `mProgresstime/mMaxProgresstime` 从未启动。
本次保留独立计时，Waila 的 `progress/maxProgress/efficiency/isActive` 改从真实在制任务生成；
不伪造原生加工字段，避免触发第二套扣料、计时与完工逻辑。旧上行仓存档没有总时长时，以剩余时间作为兼容起点。
同时运行多个任务时，进度优先显示总线任务，再显示第一个运行中的上行仓任务。

新主页参考瓶中混沌的分组终端：逐行显示在制／排队流程及独立进度条，保留机器启停与玩家背包。
原流程编辑器移为子页；保留根面板名 `aicIntegratedAssembly` 与 NEI 导入入口。
“加工与总线”页列出上行仓队列、总线在制／待输出产物和 IO 接口数量。
轻量运行计数与库存列表分别同步，进度每 tick 更新不会重建材料滚动列表。

上行仓参考 CRIB 的 Waila 明细，主动发送三组资源：已收取的排队投入、加工中的预付产物、等待回网的产物／退料。
不同任务聚合使用 BigInteger，避免多个独立 long 任务相加溢出；原始物品／流体身份发送到客户端本地化。
在制产物明确标为预付产物，不把它们伪装成未消耗的原料。GUI 也增加同样的滚动明细，并修正字面 `\n`。

### 实体样板和序号选择

参考 Box 的 `GTMachineBox.makeAE2Pattern` 与 `BoxRecipe.transOutputsToAE2Stuff`：

- “样板编码”页使用总线所选流程，亦可一键采用当前编辑流程。
- 优先消耗编码页左槽的空白／已编码样板；否则从普通输入总线取一个。右槽可手取，也可自动送往输出总线。
- 手动“编码一个样板”；打开自动编码后，每 20 tick 尝试编码一个，右槽占用则不继续消耗。
- 物品与流体各自从 1 编号，右侧预览对应序号。留空写全部、`0` 全部排除、`1,3-5` 选择第 1／3／4／5 项。
- 按实际数字检测重复，拒绝负数、倒置范围和越界；不复制 Box 按字符检测重复数字的问题。
- 样板写全部净投入与选中净产物。机器仍结算全部产物／副产物，筛选不改变生产、扣料或能量。
- 各工作流的选择器持久化，同时应用于实体编码与上行仓发布；编辑选择器会刷新 AE 声明，旧声明在刷新前也会被复核。

实体格式使用已注册的 `MTItemAssemblyPattern`，其真实 `ICraftingPatternItem` 解码器提供 long 的
`IAEItemStack`／`IAEFluidStack`，避免照搬 Box 原生样板写 int 的截断。
本地 GT 的 CRIB `PatternSlot` 和 AE 接口都按 `ICraftingPatternItem` 接纳样板，CRIB 用 `getAEInputs()` 读混合投入。
这不等同于给所有第三方旧式样板容器新增 long 支持。

### 剪贴板交换与 Shift 转移

“流程导入／导出”导出当前编辑流程（不是整个控制器的 120 个槽），复制 `AIC1:` 前缀的压缩 Base64 NBT。
内容含工序、请求次数、模块身份及两类样板输出选择器；导入替换当前编辑槽，取消发布，并复验服务器原生配方与已安装模块。
已接单快照与已预付在制产物不被改写。文本最多 30000 字符、解压 NBT 最多 1 MiB，另使用 NBTSizeTracker。

封装页为载体、控制器、存储盘、材料和输出登记原生 SlotGroup；专用过滤槽的 Shift 优先级高于材料槽，
输出只可取出。编码页的样板输入／输出也登记 Shift 转移组。未创建或运行 tools 下的验证脚本。

本轮 `gradlew --gradle-user-home D:\gradle_cache spotlessApply compileJava` 成功（BUILD SUCCESSFUL，57s）；`git diff --check` 通过。201 个集成装配中英文语言键一致，占位符及源码静态界面／状态键检查通过。未创建或运行 tools 下的测试，未提交 Git。尚未进行新界面的游戏内点击、Waila 和实机 AE／总线联动测试。


## 2026-12-06 后续：分流程主页与大订单派发热点

参考 `TST_Gui_BottledChaos` 的 processing groups 终端，而不复制 448×335 的整页尺寸或贴图：
主页改为 420×304，上部终端展示常规总线任务、各上行仓在制／排队任务与已发布的待供料流程。
每行有机器图标、来源与流程编号、名称、本批／排队数量、状态、独立进度条及代表产物预览。
长于 20 tick 的周期显示秒，短周期显示 tick；待供料不显示伪造的 `0 / 0` 进度。
下部左侧是玩家背包，右侧是编辑／样板／导入导出／诊断等入口，保留右侧 NEI 区域的常规留白。

`processingLayout` 与 `processingMetrics` 每 5 tick 生成一次；流程名字、机器／产物图标等拓扑数据独立于数量和进度。
数量和进度变化仅更新原生控件的动态值，不重建列表或重置滚动位置；新任务和拓扑变更才重建相应列表。
任务的 UUID、原流程槽号、在制图标和预览跟随任务保存；旧存档缺少这些展示信息时兼容读取。

### 大量 AE 派发时的源码热点与处理

AE2 基础接口 `ICraftingMedium.pushPattern` 本身逐次接收单份；安装 ProgHatches 后，其 CPU mixin 另有 `IMultiplePatternPushable` 批量补推扩展，见后续接入说明。
原实现每次回调都会 `workflow.write()`、比较整个控制器流程 NBT，再遍历排队列表并对每个 Job 再次 `write()`；
样板 `hashCode` 也每次遍历包含整条流程的 NBT。数量越大，这些操作重复越多，并非生成上万个独立加工计时器。

本次只优化自家 provider，不修改 AE2 任务记账或虚增样板单次投入／产出：

- 每次发布生成不可变 Advertisement：缓存流程快照、编译结果和 long 排队上限。
- 流程与环境校验按控制器 revision 缓存，正式开工仍会复核模块、环境、电压与电量。
- Advertisement 缓存其合并队列；发布刷新时只查找一次原队列，后续回调只做精确资源匹配和 long 计数增加。
- `Details` 缓存哈希；两个独立解码器的精确 NBT 相等比较也用有界弱引用缓存，兼容 CPU 存档恢复而不长期保留旧流程图。
- 投入按精确物品／流体／NBT 身份匹配；普通回调严格接收单份，批量补推使用单独的数量协议，合并数仍受投入与产物的 long 容量约束。
- 每个控制器的所有上行仓共享每 tick 最多 1024 次回调、从首次尝试起 4 ms 的接收窗口；单次正在执行的回调不被强行中断。
  超预算时用原生 `isBusy` 让 CPU 下个 tick 再派发，未成功接收的材料仍由 AE 的原生回滚路径处理。
- 同流程只保存一个合并队列计数，控制器取该计数计算并行和总 EU，一次建立一个在制批次；不会逐件执行编译或扣电。
- 派发期间同一上行仓每 tick 只标记一次 dirty；接单快照和已接收材料的退款、存档、回网机制保留。
- 绑定控制器或读取存档时清空发布缓存，避免复用上一绑定／旧队列的快捷引用。

该预算限制的是本模块接收路径；AE 自身的合成计划计算或其他模组造成的卡顿不由它替代处理。
本轮没有实机 1M 订单的耗时／TPS 数据，不能把源码热点消除等同于已验证具体提速倍数。

### 默认总线与封装说明

移除 `busEnabled`、按钮和存档开关；旧存档的开关标签忽略。有常规输入和输出接口、选定流程有效并满足原生启停条件时自动尝试加工。
未装常规接口或尚无选定流程时不反复报错，也不影响上行仓路径。在制批次仍按已预付数据完成。

封装页无控制器／材料清单时，说明文字直接使用右侧 116×116 的可用空间，不再套 24 像素高的滚动窗口。
存在真实账单时，等级说明为直接文本，只有可能超过可用高度的材料清单保留原生滚动条。

本轮 `gradlew --gradle-user-home D:\gradle_cache spotlessApply compileJava` 成功（BUILD SUCCESSFUL，1m 27s）；`git diff --check` 通过。211 个集成装配中英文语言键、占位符、静态界面／状态键及总线开关移除检查通过。未运行或新增 tools 下的验证脚本，未进行游戏内 UI／1M 订单实测，未提交 Git。


## 2026-12-06：ProgHatches 高并行核心的真正批量补推

此处不是 `allowsPatternOptimization` 或 `PatternMultiplierHelper` 的一次性样板倍增。
前一轮仅看 AE2 基础 `ICraftingMedium` 得出逐份派发，遗漏了 ProgHatches 对合成 CPU 的扩展；本轮补接这条路径。

本地协议来源均在 `tmp/Programmable-Hatches-Mod-290-daily-latest/src/main/java/reobf/proghatches/`：

- `gt/metatileentity/util/IMultiplePatternPushable.java`：`int[] pushPatternMulti(details, table, maxTodo)`。
- `main/mixin/mixins/part2/MixinMultiPattern.java`：`MixinMultiPattern_executeCrafting` 在普通首份成功后调用批量接口；
  核心的额度来自 `getMaxSkips`／`ICondenser`，并与剩余任务、CPU 材料、剩余操作数共同限制 `maxTodo`。
- `gt/metatileentity/PatternDualInputHatch.java#pushPatternMulti`：以一份配方为模板，直接累加多份缓冲。

### 接入方式

`AssemblyCraftingMedium` 在 ProgHatches 已加载且接口签名匹配时，建立一个实现 `ICraftingMedium` 和
真实 `IMultiplePatternPushable` 的稳定适配对象，并把它交给 `helper.addCraftingOption`。
CPU mixin 检查的是 AE 注册的 medium 对象，因此不能只在上行仓写一个同名方法而仍把未实现接口的 `this` 注册进去。
适配器只在注册时检查可选 API，运行回调直接转交本仓；不复制第三方接口，也不增加强制编译／运行依赖。
当前实现中，未安装该模组时改走与机器样板输入仓室共用的本地 CPU 批量入口；
已安装但可选接口不兼容时仍提供原普通派发路径。

### 材料和批数记账

- 普通 `pushPattern` 只校验、接收严格一份投入，返回 true 后由 AE 原生扣一份任务。
- 批量回调的 `table` 是这一份投入的模板，不是又一份可以提取的库存；不再次消费首份，也不更改模板栈。
- CPU mixin 预留额外原材料并给出 `maxTodo`；上行仓校验同一份模板的精确物品／流体／NBT 身份，
  将可接受的额外份数一次加入同一个 Job 计数，并返回单元素数组 `{accepted}`。
- CPU 据此扣除额外任务次数和投入、增加 waitingFor；未被接收的预留量由它原生退回。
- 接收上限取 `maxTodo` 与该 Job 的剩余 long 投入／产物容量的较小者；队列满或原生条件失效时返回 `{0}`。
- 例如首份已入队 1 批，批量回调返回 999999，最终本仓保存 1000000 批；不是 1000001，也不会再提取首份。
- 每个批量调用只做一次队列加法和一次 dirty 通知，不执行逐份循环。原控制器启动时仍按总批数计算真实并行和完整无线 EU。
- 每 tick 接收预算计算的是回调次数和接收窗口，不把一百万份补推重新拆成一百万次回调；CPU 核心自身决定可补推额度。

物品／流体均从 `MEInventoryCrafting.getAEStackInSlot` 读取，沿用现代 AE 的原生 stack type。
本次不改第三方 CPU 的预留／退回代码；旧版 ProgHatches 若自身混合流体补推有问题，仍需其对应修复版本。

上行仓 Waila 和库存明细显示“本次加载批量接收”计数，仅在实际发生批量回调后显示；
它记录批量回调接收的批数与成功调用数：ProgHatches 路径不包含普通首份，本地批量路径包含首份。
重新加载时清零，不参与资产存档和退料。
这样可以在实机判断是否真正进入批量接口，而非仅观察主线程节流后的逐份接收。

本轮经 require_escalated 请求自动审核授权，通过本地 `gradlew --gradle-user-home D:\gradle_cache spotlessApply compileJava` 使用本机现有缓存验证成功（BUILD SUCCESSFUL，4m 5s）；未复制 Gradle home 或 wrapper。`git diff --check` 通过，212 个集成装配中英文语言键及占位符一致。未新增／运行 tools 验证脚本，未实机验证高并行核心或 1M 混合物品／流体订单，未提交 Git。

## 2026-12-06：研究装配线、控制器与模块强化

### 获取配方

`MTAssemblyModuleRecipes.load()` 是 AIC 制造配方的唯一入口，由 `GTRecipes.loadRecipes()` 调用一次。
旧的四条 IV～UV 装配机配方已替换；新增控制器、等离子模块和奇异模块的制造配方。
七条配方均调用 `TTRecipeAdder.addResearchableAssemblylineRecipe`，需要研究站解锁后在装配线上制造。
调试加工模块仍只用于创造／调试，不添加生存配方。

| 产物 | 研究对象 | 装配线电压 | 总计算量 / 每秒计算量 | 装配耗时 |
| --- | --- | --- | --- | --- |
| 空白加工模块 | UIV 传感器 | UIV | 8388608 / 8192 | 60 秒 |
| 加工模块仓 | 空白加工模块 | UIV | 16777216 / 8192 | 120 秒 |
| 集成装配上行仓室 | ME 接口 | UIV | 16777216 / 8192 | 120 秒 |
| 集成装配模块 | 原生装配线控制器 | UMV | 33554432 / 16384 | 300 秒 |
| 等离子模块 | 原神锻等离子模块 | UMV | 33554432 / 16384 | 300 秒 |
| 奇异模块 | 原神锻奇异模块 | UXV | 67108864 / 32768 | 600 秒 |
| AIC 控制器 | UIV 场发生器 | UIV | 33554432 / 16384 | 300 秒 |

研究站使用与装配线同档的 `TierEU.RECIPE_*`、1A。
UIV 传感器与 UIV 场发生器也用于原生 UMV 部件研究。将物品固定容器和红石比较器无序合成为纳米研究支架，
装到纳米计算中心的 F 位。模式 1 下把研究物放入中间槽，从 NEI 将空白加工模块或 AIC 控制器拖到右侧过滤槽。
研究优先选择标记成品，留空或没有匹配成品时保持原顺序。普通原生研究站的顺序不变。
普通空白加工模块使用元数据 1，已封装模块沿用 0，避免 GT 忽略 NBT 时消耗其中的机器。旧空白件进背包后自动迁移，
也可以直接用于封装。加工模块仓的四个空白件各占装配线一个输入位。
原料以 UIV／UMV／UXV 的机壳、电路、机械部件，以及神锻机壳、`Materials.Infinity`、
`Materials.SpaceTime` 和对应超导线为主。流体为 `MUTATED_LIVING_SOLDER`、
`Infinity` 熔体和 `SpaceTime` 熔体；各配方确切数量以 `MTAssemblyModuleRecipes` 为准。
控制器配方使用 UIV 部件，无需原神锻控制器、三级环机壳或时空流体。其余模块的原生控制器／ME 接口研究与升级关系保留。此次不更换已建 AIC 的结构方块映射。

### 控制器界面与环

`MTAIC.getGuiTheme()` 使用神锻模块的 `GTGuiThemes.GORGE`；`MTAICGui` 复用原生多方块终端、
电源和结构检查控件，采用 TT 电源图标和神锻散热片。保持原生紧凑面板尺寸，不覆盖 NEI 区域。
环等级、安装数量、连接数量和当前容量均由服务端同步；旋转按钮通过 `BooleanSyncValue.allowC2S()` 控制。

`MTAIC.getModuleLimit()`：一环（主结构）8、二环 12、三环 16；未成型为 0。
控制器运转时按结构中模块槽的稳定扫描顺序连接前 N 个模块，多余模块断开待机，GUI 给出升级提示。
每 20 tick 重建模块槽列表，并断开已经移走／替换的模块；全结构复查前也断开旧引用，避免残留连接。

控制器 NBT 键 `AICRingRotation` 默认 true，旧存档缺少此键时保持原有旋转。
`saveNBTData`／`loadNBTData` 和 `setItemNBT` 都保存此设置，因此世界重载与拆装均保留开关。
`TileEntityAICCore` 单独保存动画累计 tick 和时间基点，通过 S35 同步。
关闭旋转会冻结环的当前相位，恢复时继续，不关闭核心球、不隐藏环、不改变空气结构校验。
环时间按 3600 tick 取模（与三组角速度的公共周期相同），避免老世界的 float 时间损失角度精度。

2026-12-12 环成型／复原修复（`MTAIC`）：
- 环收起或存在待恢复方块时，锁定扳手换面、旋转和翻转；保存收起时的 `AICRingFacing`。
- 收起时逐格验证材质并记录实际移除的方块；复原只填真正的空气，不覆盖方块或 TileEntity。
  冲突位置保存在 `AICPendingRingBlocks`，每 20 tick 重试；拆控制器时，未复原的材料在控制器处掉落。
  `AICStoredRingBlocks` 保存已收起的方块，旧存档首次 tick 按原环等级迁移。
- 结构包围盒的区块未全部加载时，保留实体／收起状态，断开模块并暂停控制周期；加载后复查。
  模块探测、核心同步、逐格复原都先检查区块，不为这些操作强制加载区块。
- 生存建造把片段返回的 -1 视为该片段完成，继续下一片段；已收起的环不重复搭建，支持补建后续环。
- 核心保存控制器坐标；核心所在区块重新加载后检查控制器归属，清理控制器已拆除的残留动画。
- 机器方块更新限流期间保留一次待处理更新，避免恢复／升级事件被直接丢弃。

### 等离子与奇异模块

| 项目 | 此前 AIC | 此次 AIC |
| --- | --- | --- |
| 固定周期 | 20 tick | 1 tick |
| 无线每批耗电 | 处理电压 ×20 | `max(1, floor(处理电压 / 4))` |
| 并行电力预算 | 处理电压 ×1A | 处理电压 × `min(INT_MAX, LONG_MAX / 处理电压)` A |
| 等离子产物 | 神锻原配方数量 | 所有产物 ×4，投入不变 |
| 奇异粉侧等离子投入 | 每种 129600 L | 每种 32400 L |
| 奇异流体侧／时间／空间投入 | 每种 100000 L | 每种 25000 L |
| 电路 1 磁物质产出 | 59600 L | 238400 L |
| 电路 2 简并态产出 | 50000 L | 200000 L |

两种模块并行上限仍为 `Integer.MAX_VALUE`，实际受材料、输出保护与 long 电力预算约束。
等离子和奇异模块默认处理电压为 `TierEU.RECIPE_MAX`，单份配方先校验该上限。扩展安培只用于增加并行预算。
无新版标记的旧存档若保存值为 2000000000，会一次性迁移到新默认值。其余电压和新版手动选择的同值保留。
奇异配方按流体注册名和数量固定槽位次序，旧工作流仅在必耗流体的完整身份、数量和其他条件都相同时允许顺序差异。
按原有固定整批计费规则扣电，不额外乘并行；集成装配模块单独按运行计划计费。

等离子 `getProcessingRecipe()` 缓存原配方的深拷贝并放大产物，再交给原生 `ParallelHelper`，
因此输出空间检查使用放大后的数量，原神锻配方池不会被改写。奇异配方仅修改 AIC 自有配方池。
这两种固定周期模块使用原生 helper，避免全局“一次性长批次”模式以原时长限制并行上限；
输入先模拟，确认无线电量足够并扣电后才真实消耗，long 输出由原生 helper 拆成 int 分块。

对照来源：GT5U 5.09.54.264 的 `MTEPlasmaModule`、`MTEExoticModule`、`GodforgeMath` 和
`MTEBaseModule`。原神锻基础并行分别为 512／64，需升级解锁等离子层级／多步，奇异单份输出
分别为磁物质 576 L 或简并态 1000 L；其升级体系仍可改变并行、超频与折扣。
本次明确强化的是 AIC 的固定周期、单份产量与整批耗电，未修改原神锻升级树。
### 控制器 UIV 降档与精简提示

AIC 控制器独立调用研究装配线 API：研究对象 UIV 场发生器，研究／装配线均为 UIV、研究 1A；
总计算量 33554432，每秒 16384，装配 300 秒。对应 `MTAssemblyModuleRecipes.load()` 最后一条配方。
部件：UIV 机壳 ×8、电路 ×32、场发生器 ×16、机械臂 ×16、传感器 ×8、发射器 ×8；
材料：`Materials.Infinity` 框架 ×16、致密板 ×16，`SuperconductorUIV` 十六倍导线 ×16。
流体：突变活性焊料 18432 L、无尽熔体 9216 L、润滑油 64000 L。
价格通过 UIV 部件数量保留溢价，不再消耗原神锻控制器、UXV 部件、三级环机壳或时空材料。
其他模块／仓室配方及研究等级保持现状。

三种机器模块的 tooltip 精简为用途、性能与连接条件；奇异配方仅列电路选择和单份产量，
完整等离子投入量由 NEI 配方页展示。加工模块物品与调试变体提示同步缩短。
所有文字同时维护中英文；结构说明调用与实际加工数值不变。

## 2026-12-13：集成装配使用流程修复

- 最终配方页新增物品／流体独立序号筛选，与实体编码共用每流程设置。上行仓的 AE 声明只包含所选产物；
  Job、实际加工、副产物与退料仍使用完整流程快照。选择器改变会增加控制器 revision，旧 Advertisement 接单前也复核声明。
- 服务端手动发布补齐选择器、环境与电压检查，发布按钮使用相同有效条件；失败时撤销发布并显示原因。
- 封装与编码的真实槽位在主页面统一登记、持续同步，子页面仅引用这些槽位，避免按打开顺序动态追加槽位。
  关闭的页面不再参与转入／取出。Shift 优先级按 MUI 的升序规则调整为专用槽 10／20／30、材料槽 100。
  这些修改针对客户端 ghost 与隐藏槽位接收路径，尚未以实机复现证明所有 ghost 现象消失。
- 实体样板继承 AE `ItemEncodedPattern`，复用原版编码样板贴图、Shift 产物图标、悬停产物与 Shift 投入提示、
  NEI 样板预览入口以及潜行右键清空为空白样板的行为；保留原有 long 物品／流体解码。
- 集成装配自己的资源列表、Waila 明细与样板悬停流体标签统一为 L，只改变单位显示。

经自动审核授权，使用仓库本地 `gradlew.bat --offline --gradle-user-home D:\gradle_cache` 完成
本次 6 个 Java 文件的限定格式化和 `compileJava`，BUILD SUCCESSFUL（1m 7s）。
`git diff --check` 通过，中英文各 215 个集成装配语言键与占位符一致。未复制 Gradle home／wrapper，
未运行或新增 tools 验证脚本，未提交 Git；未进行游戏内 Shift 转移、AE 筛选合成及样板预览操作复测。

### 后续：导入草稿、上行仓批量发配与新旧控制器

- 配方导入页关闭时重置草稿执行次数为 1；NEI 导入新配方、切换模块、搜索与翻页选择配方也重置次数。
  已保存步骤的次数仍由独立的步骤编辑字段管理。MUI 子面板会缓存，故使用 PanelSyncManager 的关闭监听处理重开。
- 上行仓实现 MachinePatternMedium.Bulk，未安装 ProgHatches 时接入已有 CPU 批量入口。
  本地回调请求本次总份数，CPU 只额外预留并扣除 accepted - 1 份；ProgHatches 保持普通首份后追加的原协议，
  两套 CPU 修改按模组是否存在互斥。上行仓声明 batchInputLimit=Long.MAX_VALUE，机器输入仓室默认 Integer.MAX_VALUE；
  CPU 另按合并材料数量、产物与能量收紧批数，避免大材料样板退化成逐份发配或乘法溢出。
- AssemblyMachineCatalog 的普通／调试配置缓存改为控制器注册 ID、profile 与 debug 标记。
  GT5U 264 中旧离心机 790 与新离心机 15512 同名 industrialcentrifuge.controller.tier.single；
  旧电解机 796 与新电解机 15514 同名 industrialelectrolyzer.controller.tier.single。
  NEI 从低 ID 枚举后，旧的按名称缓存会让新控制器命中旧结构和旧控制器账单，调试模块也会要求旧控制器。
  现在按实际注册机器分别读取原生结构、列材料与封装，NEI 和封装交易共用此修复。后续新增可封装多方块机器时，还需把控制器完整类名加入 `AssemblyMachineCatalog.MULTIBLOCK_WHITELIST`，结构复杂时再补专用材料适配。
