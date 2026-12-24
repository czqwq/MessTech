# Refined Storage 2 的 GTNH 配方

注册入口是 [RSRecipes.register()](../../src/main/java/com/refinedmods/refinedstorage/legacy/recipe/RSRecipes.java)，由独立的 `refinedstorage` 子模组在加载 GregTech 和 New Horizons Core 后调用。只增加 RS 配方，保留原有 ME 配方。物品和方块都使用本模组的注册名。

## 从第一套网络开始

1. 组装机设为 **15 号**，制作富石英铁、富石英铜、硅和处理器粘合物。电路组装机也设为 **15 号**，用铁、金、钻石的板材分别制作三档粗制处理器，再用熔炉烧成基础、进阶和高级处理器。三档分别使用 LV、MV、HV 电路和相应电压。
2. 组装机继续使用 **15 号**。先制作机器外壳、线缆和两种核心，再制作控制器、磁盘驱动器、终端和磁盘外壳。控制器和磁盘驱动器需要钛板，整套网络的材料进度高于部分配方标出的机器电压。
3. 电路组装机改用 **3 号**制作物品存储元件，或 **4 号**制作流体存储元件。工作台上用磁盘外壳与一个元件无序合成磁盘。也可用一个元件、一个机器外壳、六个富石英铁和一个红石合成同档存储方块。

## 四档存储元件

物品元件参考 NHCore 的 `CircuitAssemblerRecipes.run()`，流体元件参考 `ScriptAE2FC.loadRecipes()` 中的前四档。流体按 RS 本身的桶数分档。每档均需对应的电路、基板及处理器。物品额外消耗 1 个 RS 硅，流体额外消耗对应的电动泵。

| 物品 / 流体 | 电路组装机 | 主电路 | 辅料 | 基板 | 物品处理器 | 流体处理器与泵 | 超净间 |
|---|---|---|---|---|---|---|---|
| 1k / 64B | LV | 2 × ULV | 2 × 充能赛特斯石英粉 | 覆膜电路基板 | 物品处理器 I × 1 | 流体处理器 I × 1，电动泵（LV）× 1 | 否 |
| 4k / 256B | LV | 4 × LV | 16 × ULV | 电路基板 | 物品处理器 I × 1 | 流体处理器 I × 1，电动泵（LV）× 2 | 是 |
| 16k / 1024B | MV | 4 × MV | 16 × LV | 进阶电路基板 | 物品处理器 II × 1 | 流体处理器 I × 2，电动泵（MV）× 1 | 是 |
| 64k / 4096B | HV | 4 × HV | 16 × MV | 高级电路基板 | 物品处理器 II × 1 | 流体处理器 I × 4，电动泵（MV）× 2 | 是 |

后三档可将辅料替换为 **4 个同类型的前一档散装元件**。两条路线都保留对应的超净间、处理器、基板和电压要求。电路组装机每批需 10 秒，调用 GT5U 的 `SubstituteFluidStack.soldering(HALF_INGOTS)`，焊锡基准量为 72 mB，锡和铅的替代用量由 GT5U 决定。编程电路与 NHCore 的 1 号、Applied Botania 的 2 号区分。

表中的电压仅指最后一步。NHCore 的 `ScriptCoreMod` 用 HV 工序生产物品处理器 I，用 EV 工序生产物品处理器 II 和流体处理器 I。RS 配方直接使用这三种 NHCore 物品。

## 与 NHCore 的对照

| NHCore 参考 | RS 实现与取舍 |
|---|---|
| ME控制器、ME驱动器 | 沿用 HV 组装机、4 块钛板和 HV 电路。控制器使用 2 个高级处理器和 4 个福鲁伊克斯水晶。磁盘驱动器使用机器外壳、磁盘外壳、箱子和线缆。 |
| ME接口、流体接口 | 物品传输接口用 EV机械方块、4 块钛板、两种核心和 2 个流体处理器 I。输入总线和输出总线同时使用电动活塞（LV）与电动泵（LV）。 |
| 分子装配室 | 自动合成仓消耗一台进阶组装机 III、4 块钛板、两种核心和 2 个高级处理器。自动合成仓管理器单独消耗机械臂（EV）。 |
| ME终端、合成与样板终端 | 终端使用电脑屏幕覆盖板和钛板。空白终端与高级处理器、工作台或空白样板合成对应的终端。 |
| 无线终端、致密能源元件 | 无线终端和无线自动合成监视器都用 2 个 LuV 电路与巨型超高压电池箱。无线访问点使用发射器（HV）。网络接收器和网络变送器使用力场发生器（EV），以传感器（EV）或发射器（EV）区分方向。 |
| 基础卡、高级卡与加速卡 | 空白升级用金、铝和红色合金，速度升级追加铂、钛、福鲁伊克斯水晶和两档处理器。堆叠升级消耗 4 个速度升级。 |

## 工作台与数据保护

[WorkbenchRecipes](../../src/main/java/com/refinedmods/refinedstorage/legacy/recipe/WorkbenchRecipes.java) 保留上游磁盘封装、存储方块、终端转换、后备权限卡和附魔升级的工作台操作。时运 I、II、III 与精准采集 I 分别核对附魔书的实际附魔及等级。含时运和精准采集两者的书没有唯一结果，不接受合成。

配方不消耗磁盘、存储方块、磁盘驱动器或便携终端。扩容时可以用高阶元件对已有介质[直接升级](storage.md)，也可先搬空介质并拆出元件，再走同类元件升级路线。终端、样板和权限卡的转换拒绝有非空 NBT 的输入。上游把玻璃、红石、富石英铁与元件直接合成磁盘的路线会绕过本包的磁盘外壳材料门槛，因此保留用外壳封装的路线。创造模式物品和调试棒无生存配方。

手持单个空磁盘或空存储方块，对空气潜行右键可以拆解。磁盘返还同档存储元件和磁盘外壳，存储方块返还同档存储元件、机器外壳、六个富石英铁和一个红石。背包装不下的材料会掉落。服务器会检查介质是否仍在使用或持有待退回的合成材料。

## 工作台染色

将一个可染色的 RS 方块与一份染料放在任意两个工作台格内，可以直接换色。支持 Forge 矿物词典的 `dyeBlack` 至 `dyeWhite` 共 16 色。只有通用 `dye` 标签或同时匹配多个颜色的材料无法确定目标颜色，不能用于这项配方。

[RecoloringRecipe](../../src/main/java/com/refinedmods/refinedstorage/legacy/recipe/RecoloringRecipe.java) 对应上游 `recipe/coloring/` 的 20 种方块。每次只产出一个方块，保留输入方块的电量、名称、扳手保存的配置和待返还物品等数据。染回默认色时移除颜色标签。线缆和线缆类设备的默认色是灰色，其他可染色设备的默认色是淡蓝色。染回默认色且没有其他标签的终端可继续用于合成终端或样板终端的转换。

## 核对位置

- `tmp/refinedstorage2-develop/refinedstorage-common/src/generated/resources/data/refinedstorage/recipe/` 包含上游制作配方。合并同一产物的多种做法并排除染色后，共 80 种生存产物。移植版额外提供 6 条同类型前级元件路线。
- `tmp/nhcore299src/com/dreammaster/gthandler/recipes/CircuitAssemblerRecipes.java` 第 844–886 行与 `scripts/ScriptAE2FC.java` 第 423–469 行给出物品和流体四档电路组装机配方。`scripts/ScriptCoreMod.java` 第 825–848 行给出处理器工序。后两项相对于 `tmp/nhcore299src/com/dreammaster/`。
- 同目录下的 `gthandler/recipes/AssemblerRecipes.java` 第 4595–4604、4659–4687、4752–4816、4837–4868、4977–4986 行和 `scripts/ScriptAppliedEnergistics2.java` 第 686–773、1140–1249、2225–2399 行分别给出设备、卡片、终端及相关材料门槛。
- `tmp/GT5-Unofficial-5.09.54.264/src/main/java/gregtech/api/` 下的 `util/GTRecipeBuilder.java`、`objects/SubstituteFluidStack.java` 和 `recipe/RecipeMaps.java` 定义单位、可替代焊料与机器输入数量。
