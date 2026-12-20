# OC2 工作台配方

在 NEI 里查 `oc2` 的物品即可看到配方。前期先用铁锭、红石和红石比较器制作晶体管，再用晶体管、铜锭和黏土球制作电路板。把螺丝刀扳手和书放入合成栏可得到计算机专家手册。合成手册、刻录、擦除和修复均保留工具。

## 刻录系统与固件

每次把一种介质和一个处理器放进合成栏，无需指定位置。输出会替换原介质上的内容，重要数据请先备份。

| 介质 | 处理器 | 输出镜像 | 标识 |
|---|---|---|---|
| 闪存 | RISC-V | Sedna 固件 | `flash/riscv` |
| 闪存 | Z80 | CP/M 引导固件 | `flash/z80` |
| 小型硬盘 | RISC-V | OpenOS II | `hdd/openos2` |
| 大型硬盘 | RISC-V | Linux | `hdd/sedna` |
| 软盘 | Z80 | CP/M 2.2 系统盘 | `floppy/cpm` |

Linux 需要服主按[镜像说明](media.md)安装系统盘。客户端会收到服务器的可用状态，无需自行安装。NEI 可展示这项配方，服务器缺少镜像时工作台没有输出，也不会消耗材料。

## 擦除与修复

把螺丝刀扳手和一件闪存、软盘或任意容量的硬盘放入合成栏。结果取决于介质当前状态。

| 合成前 | 操作结果 |
|---|---|
| 正常 | 返回同型号空白介质，移除预装镜像和旧数据引用 |
| 数据待确认 | 确认继续使用，保留原数据引用与预装镜像 |
| 数据损坏 | 移除损坏的存储引用，保留原预装镜像以便下次挂载时重建 |

后两种状态会阻止处理器直接刻录。要清空一件待确认或损坏的介质，请先用扳手处理一次，再用扳手擦除。配方预览不会写入原物品或改动存档文件。

## 从 1.21.1 移植到 1.7.10 的调整

- 充电器优先使用 Et Futurum Requiem 的铜活板门。没有注册 `etfuturum:copper_trapdoor` 时，改用原版木活板门。
- 扫描模块以末影之眼替代 1.7.10 缺少的望远镜。
- 金属、宝石、红石和玻璃使用 Forge 矿物词典。木箱使用 GT 的 `craftingChest`，该词条为空时使用原版箱子。木质和石质按钮可混用，对应 `craftingButtonOC2`。
- 原版工作台和自动合成使用 Forge 物品容器钩子返还螺丝刀扳手和处理器。刻录与擦除配方继承 `ShapelessOreRecipe`，由 NEI 的无序合成页显示。
- 上游 `common/src/generated/resources/data/oc2/recipe/` 包含 39 个有序、2 个普通无序、11 个工具配方和 1 个动态修复定义。移植版的 [Recipes.java](../../src/main/java/li/cil/oc2/recipe/Recipes.java) 注册 52 条配方，工具配方中的手册使用普通无序合成，五种介质的擦除和动态修复由 [MediaRecipe.java](../../src/main/java/li/cil/oc2/recipe/MediaRecipe.java) 根据 [MediaState.java](../../src/main/java/li/cil/oc2/storage/MediaState.java) 选择。创造模式专用的 `creative_energy` 与 `cpu_creative` 沿用上游限制，没有生存配方。
