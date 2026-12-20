# Refined Storage 2 移植说明

MessTech 的同一份 JAR 内包含独立的 Forge 子模组 `refinedstorage`。它通过 [RefinedStorage.java](../../src/main/java/com/refinedmods/refinedstorage/legacy/RefinedStorage.java) 加载，依赖 New Horizons Core（`dreamcraft`）和 GregTech。[RSContent](../../src/main/java/com/refinedmods/refinedstorage/legacy/RSContent.java) 在预初始化时注册方块、物品和方块实体，[RSRecipes](../../src/main/java/com/refinedmods/refinedstorage/legacy/recipe/RSRecipes.java) 在后初始化时添加配方。配置文件为 `config/refinedstorage.cfg`。

## 第一套网络

1. 按[GTNH 配方阶段](recipes.md)制作控制器、线缆、终端、磁盘驱动器和磁盘。控制器和驱动器需要钛板，后三档存储元件需要超净间。
2. 用线缆连接设备，给控制器接入 RF 或 IC2 EU。可并联多个控制器，详见[供电说明](power.md)。
3. 把物品盘或流体盘放入驱动器，从终端存取资源。[存储方块](storage.md)也可以直接接入网络。磁盘内容由世界存档保存，物品上的 UUID 指向该存档中的记录，单独复制物品无法跨存档搬运内容。
4. 用[样板终端](pattern.md)编写工作台合成或机器加工样板，放入自动合成仓。加工设备的产物需要送回网络。还可接入[外部存储](external.md)、[无线设备](wireless.md)和[建造器与破坏器](world.md)。

## 代码与移植范围

源代码来自 `tmp/refinedstorage2-develop`，上游许可与来源说明保存在 [META-INF/refinedstorage](../../src/main/resources/META-INF/refinedstorage/)。`api` 和 `query` 保留上游存储、网络、自动合成与查询逻辑，`legacy` 负责 Minecraft 1.7.10 的注册、存档、交互和渲染适配。染色使用方块实体状态和物品 NBT。现代版切石机、锻造台样板未移植。

本轮只做主源码编译与静态审查。实际进服、配方在 NEI 中的显示、带盘拆装与重载存档、自动合成中途断电恢复仍需游戏内验证。
