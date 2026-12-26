# Refined Storage 2 移植说明

MessTech 的同一份 JAR 内包含独立的 Forge 子模组 `refinedstorage`。它通过 [RefinedStorage.java](../../src/main/java/com/refinedmods/refinedstorage/legacy/RefinedStorage.java) 加载，依赖 New Horizons Core（`dreamcraft`）和 GregTech。[RSContent](../../src/main/java/com/refinedmods/refinedstorage/legacy/RSContent.java) 在预初始化时注册方块、物品和方块实体，[RSRecipes](../../src/main/java/com/refinedmods/refinedstorage/legacy/recipe/RSRecipes.java) 在后初始化时添加配方。配置文件为 `config/refinedstorage.cfg`。

## 第一套网络

1. 按[GTNH 配方阶段](recipes.md)制作控制器、线缆、终端、磁盘驱动器和磁盘。基础组装机即可完成 LV 入门网络。物品盘和流体盘从 LV 到 EV 每个阶段解锁一档。
2. 用线缆连接设备，给控制器接入 RF 或 IC2 EU。可并联多个控制器，详见[供电说明](power.md)。
3. 把物品盘或流体盘放入驱动器，从终端存取资源。[存储方块](storage.md)也可以直接接入网络。磁盘内容由世界存档保存，物品上的 UUID 指向该存档中的记录，单独复制物品无法跨存档搬运内容。
4. 用[样板终端](pattern.md)编写工作台合成或机器加工样板，放入自动合成仓。加工设备的产物需要送回网络。可通过 [Exposer](exposer.md) 让 AE2 存取 RS 物品。还可接入[外部存储](external.md)、[无线设备](wireless.md)和[建造器与破坏器](world.md)。

## 代码与移植范围

源代码来自 `tmp/refinedstorage2-develop`，上游许可与来源说明保存在 [META-INF/refinedstorage](../../src/main/resources/META-INF/refinedstorage/)。`api` 和 `query` 保留上游存储、网络、自动合成与查询逻辑，`legacy` 负责 Minecraft 1.7.10 的注册、存档、交互和渲染适配。染色使用方块实体状态和物品 NBT。现代版切石机、锻造台样板未移植。

## 使用与升级

移植版 `3.2.1-dev-mc1.7.10-r3` 新增方块 `refinedstorage:exposer`，并调整 GTNH 配方。请给客户端和服务器安装同一版本。原有方块注册名、磁盘 UUID、存档格式与容量保持不变。

- [终端和自动合成操作](grid.md)介绍置顶、NEI 缺料预览、树形计划、完成通知与合成格清理。
- 手持 RS 扳手或 GT 登记的扳手右键旋转设备，潜行右键拆卸。安装的磁盘、样板、网络卡和升级随设备保留。合成格、接口内的普通物品和权限卡单独掉落，便携终端的盘继续使用原本的独立槽。携带槽位数据过大或无法完整编码时，槽内物品会单独掉落。带盘设备的物品提示可查看内容。
- 潜行手持染料右键设备，或在工作台把设备与染料组合，可改变颜色。工作台染色保留配置、盘位与电量。参见[配方说明](recipes.md)。
- 安装权限管理器后，**空管理器会锁定普通玩家的网络操作**。放置者始终能打开、配置、拆掉自己的管理器。旧档放置者如果失去访问权，可先将权限卡绑定自己，配置所需权限，再放进自己的管理器。不同放置者的权限分别检查。断电和红石停机仍保留保护。在线 OP 与开启命令的单机房主有管理权限，机器和假玩家不继承此权限。
- 存取优先级可以同时修改。Ctrl + 点击只修改存入优先级，Alt + 点击只修改取出优先级。设备过滤格会显示上次操作结果。启用模糊匹配或扩大过滤范围时，留意面板上销毁多余资源的设置。

世界交互、跨维度重新连接、断电时取消任务以及第三方机器的回调行为仍需在整合包内验证。
