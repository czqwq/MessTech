# 磁盘、存储方块与便携终端

## 选择介质

磁盘驱动器有 8 个槽，可以混装物品和流体磁盘。存储方块内置一份同档容量，直接接入网络即可。手持或放置的便携终端只读写槽内的 1 张磁盘，独立于附近的网络。制作方式与 GTNH 阶段见[配方说明](recipes.md)。

| 物品档位 | 物品数量 | 流体档位 | 流体容量 |
|---|---:|---|---:|
| 1k | 1,024 | 64B | 64,000 mB |
| 4k | 4,096 | 256B | 256,000 mB |
| 16k | 16,384 | 1024B | 1,024,000 mB |
| 64k | 65,536 | 4096B | 4,096,000 mB |

容量按物品个数或流体毫桶数累计。存入不同种类的资源没有额外开销。创造模式介质的实现上限为每个介质 `Long.MAX_VALUE` 个物品或 mB。普通磁盘在占用率达到 75% 时显示接近满载，达到 100% 时显示满载。

## 优先级、过滤与销毁

- 驱动器的全部磁盘共用一组设置，存储方块各自设置。存入和取出分别按优先级从高到低处理。访问模式可设为双向、只存入或只取出。
- 存储过滤只限制写入。即使后来把某种资源列入黑名单，也能按访问模式取出已有库存。默认空黑名单允许所有资源，空白名单拒绝所有资源。模糊匹配忽略 NBT，可忽略耐久度，同时保留区分材料变种的元数据。
- **销毁多余资源会永久删除溢出部分。** 必须显式启用销毁，白名单中有相符的资源，并且存在可用的同类介质。驱动器先尝试所有匹配的槽位。若仍有余量，本设备直接接收并销毁，优先级更低的设备不会再收到这部分资源。终端只统计实际存入的数量。

## 搬运与扩容

磁盘接口的前 3 槽是输入，后 3 槽是输出。可将磁盘中的资源转入网络，或反向把网络中的资源转入磁盘。过滤器决定搬运范围。来源中没有符合条件的资源，或反向写入的磁盘已满时，磁盘移到空闲输出槽。网络暂时没有空间时会保留未转出的资源并稍后重试。

在线的磁盘接口会独占输入和输出槽中的磁盘，磁盘内容不会直接出现在终端库存中。相同 UUID 正被其他设备使用时，该槽显示为未激活，待对方释放后重试。转出期间如果外部库存实际接收量少于模拟结果，接口会先把余量退回原盘，再释放占用。原盘上仍有该资源时保留最后一次玩家操作记录。

每次工作合计搬运最多 1 个物品或 1,000 mB。安装堆叠升级后为 64 个物品或 16,000 mB。工作间隔为 `max(1, 9 - 2 × 速度升级数)` tick。共 4 个升级槽，最多装 1 个堆叠升级。

已有内容的磁盘和存储方块可以直接扩容。手持同类型、容量更大的存储元件，任选一种操作。

1. 将介质放在快捷栏中所持元件的下一格，潜行右键空气。第 9 格的下一格是第 1 格。
2. 潜行右键磁盘驱动器。驱动器中必须恰好有 1 张符合条件的磁盘，并且操作者拥有打开、配置、存入和取出权限。

生存模式下消耗 1 个高阶元件并返还旧元件。扩容保留原 UUID、内容、已有标签和玩家操作记录，可跨档升级。禁止物品与流体之间互换、降级、转为创造模式介质和升级正在别处使用的介质。上游 `StorageContainerUpgradeRecipe` 依赖按工作台配方返还原元件，1.7.10 版通过上述交互在服务端完成交换。

## 存档与恢复

服务端将资源保存在世界目录的 `data/refinedstorage_storages.dat`，由 Forge 多维度共享的 `World.mapStorage` 管理。介质的 `rsStorage` 指向对应 UUID，`rsStored` 仅缓存上次已知用量。复制带 UUID 的物品不会复制库存。同一 UUID 只能由一个槽位持有，原槽释放后其他驱动器才可挂载。已初始化的介质只有在服务端确认没有占用且库存为零时才可拆解。

迁移或回档请一并备份玩家数据、区块和上述文件。单独复制物品 NBT 到别的世界无法带走其中的资源。缺失引用、介质类型不符、数量越界或文件版本无法识别时会拒绝挂载。因模组暂时缺失而无法解析的资源仍保留原始记录，并占用对应容量。恢复对应模组后重新加载世界即可再次尝试解析。此格式不直接读取现代 RS2 存档。

## 代码与核对位置

- [RSStorage](../../src/main/java/com/refinedmods/refinedstorage/legacy/storage/RSStorage.java) 管理容量、掉落物引用与挂载生命周期。[DiskMount](../../src/main/java/com/refinedmods/refinedstorage/legacy/storage/DiskMount.java) 处理过滤、访问模式和已接收量与实际库存的差异。指示灯阈值来自 `api/storage/StateTrackedStorage.computeState`。
- [StorageDisk](../../src/main/java/com/refinedmods/refinedstorage/legacy/storage/StorageDisk.java) 与 [RSStorageData](../../src/main/java/com/refinedmods/refinedstorage/legacy/storage/RSStorageData.java) 负责资源、操作记录与世界存档。实际读写使用上游 `StorageImpl`、`LimitedStorageImpl` 和 `RootStorageImpl`。
- [DiskInterface](../../src/main/java/com/refinedmods/refinedstorage/legacy/storage/DiskInterface.java) 和 [DiskUpgrade](../../src/main/java/com/refinedmods/refinedstorage/legacy/storage/DiskUpgrade.java) 对应上游 `StorageTransferNetworkNode`、`StorageTypes`、`UpgradeContainer` 和 `StorageContainerUpgradeRecipe`。接口由 [RSNetworks](../../src/main/java/com/refinedmods/refinedstorage/legacy/network/RSNetworks.java) 统一挂载，转出时复用当前介质的有序资源列表，填入新资源或卸载后重新建立。参考源码在 `tmp/refinedstorage2-develop/`。
- [RSStorageDataTest](../../src/test/java/com/refinedmods/refinedstorage/legacy/storage/RSStorageDataTest.java) 覆盖容量、重复挂载、模拟操作、白名单销毁、存档、扩容和损坏记录。跨维度搬运、方块掉落、漏斗操作与多人交互需要在实际世界中验证。
