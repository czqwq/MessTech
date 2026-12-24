# OC2 转运器与世界设备

`li.cil.oc2.device.world` 负责总线查询、转运器和机器人共用的物品、流体操作。`device.vanilla` 负责熔炉、酿造台、信标、比较器、刷怪箱、告示牌、音符盒和唱片机等方块的回调。Et Futurum 的额外设备按模组存在性加载。

## 设备寻址

转运器方块沿用上游的世界方向。下、上、北、南、西、东分别为 0 至 5，不随放置朝向旋转。机器人先由机器人模块解析相对方向。`WorldAccess` 将到达目标的方向取反，得到目标受操作的一面。

计算机以方块设备地址和 `oc2:computer` 别名提供 `item_handler`。启用耗能且具有缓冲时，同一地址还提供 `energy_storage`。磁盘和闪存驱动器的六个面都可以查询介质槽，块设备的挂载方向由存储模块单独处理。

外接软驱和闪存驱动器的介质槽只容纳一件对应介质。启用 `ownerOnly` 时，普通漏斗和其他没有主人身份的库存接口看不到这个槽位，也不能插盘或取盘。主人仍可手动插拔。同主人的 OC2 转运器和机器人通过 Forge 保护检查后可以带电换盘，也能操作无主驱动器。关闭 `ownerOnly` 时，普通漏斗可直接插拔介质。换盘前应先让客体停止访问磁盘，宿主保存失败时驱动器会保留原盘。

计算机的 4 个卡槽和机器人的 4 个模块槽可以为已安装的外部物品暴露 `fluid_handler`、`energy_storage` 或 `item_handler`。查询使用物品副本，分别通过 Forge 容器、CoFH 物品 RF 接口、原生 OC 物品库存驱动及 GT 工具箱适配器读取。RF 物品的收发能力由模拟收发 1 RF 判断，满电或空电时结果会变化。挂载和读取均检查槽位规则，旧存档中可取回但已失效的卡不参与挂载。

## 机箱和机器人

总线接口朝向另一台机箱的正面时，可读取对方的 `item_handler`。启用计算机能量缓冲时，还能从同一接口地址读取 `energy_storage`。读取时重新检查实际方块、世界、坐标、机箱朝向、所有者和 Forge 保护事件。这两个查询设备都不能改动目标。

转运器和机器人可以从相邻任一面查询机箱的 14 个硬件槽，每槽最多一件。只有机箱已关机、虚拟机未运行且未启动时才能提取、插入、交换或改名。提取 CPU 或扩展卡前先刷新已安装设备的状态，随后通过原硬件库存移出，插入时仍受各槽的硬件类型限制。主机不能通过自己的转运器改动本机硬件。普通漏斗缺少可核验的设备主人身份，只有关闭 `ownerOnly` 且机箱停机后才能操作硬件槽。

相邻机器人提供 12 个货舱槽和一个容量为 12 桶的液罐。工具槽与已安装的模块不参与转运。机器人移动时只在中心所在方块提供这两个接口。交互和实际操作时会重新检查机器人的存在状态、世界、实体 ID、位置和权限。回收、卸载或移动会使本次操作持有的引用失效。实体交互还要通过 Forge 的 `EntityInteractEvent`。

启用 `ownerOnly` 时，外部机箱和机器人的操作者与目标必须有相同且非空的主人 UUID。区块保护仍使用 OC2 伪玩家身份，不能凭伪玩家身份取得设备所有权。

## 物品查询中的公开字段

`WorldDevices.item` 供库存查询和 RPC 物品序列化共用。`components.minecraft:enchantments.levels` 最多检查 `ench` 前 32 项，只取有效的 `id` 和 `lvl`。原版 1.7.10 的附魔编号转换为资源名，例如编号 32 对应 `minecraft:efficiency`。其他模组的旧版附魔没有统一注册名，使用十进制编号字符串。重复编号保留最后一个有效等级。

`components.minecraft:custom_data.oc2.capacity` 只公开整数容量。读取时依次检查 `oc2Capacity` 和 `oc2.capacity`，不对磁盘容量应用内存条的对齐规则。其余自定义数据、附魔项中的附加字段、介质引用与机器状态均不随物品视图返回。

## 两套槽位语义

| 接口 | 编号和行为 |
|---|---|
| OC2 `getItemSlotCount`、`getItemStackInSlot`、`moveItems` | 按 `ISidedInventory.getAccessibleSlotsFromSide` 返回的顺序从 0 编号。单次最多移动一个来源栈到一个目标槽。三参数 `moveItems` 允许拾取或丢出掉落物。 |
| OC1 `getInventorySize`、`getStackInSlot`、`getAllStacks` | Lua 侧按原生库存物理槽从 1 编号，Java 侧从 0 编号。批量查询每页最多 64 槽，空槽为空表。 |
| OC1 `getSlotStackSize`、`getSlotMaxStackSize`、`setStackDisplayName` | 前两者读取物理槽内物品的数量及堆叠上限。改名要求该面同时允许提取和插入，去除首尾空格后最多 256 个 UTF-16 单元，空名清除自定义名。 |
| OC1 `store`、`compareStackToDatabase` | 需要原生 OC 联动已启用、主机能访问对应数据库。写入物品副本，返回该位置原先是否有记录。OC2 物品只接受公开显示、附魔和介质属性，拒绝携带存储引用或机器内部状态的物品。 |
| OC1 `transferItem`、`swap` | 物理槽映射回对应侧面的可操作槽，检查提取、插入和目标类型限制。自动转运可以将一个来源栈分配到多个目标槽。安全交换要求两槽都有物品。 |
| OC1 `transferFluid` | `sourceTank` 沿用原生 OC 的 0 起始参数，缺省为 -1。Forge 1.7.10 只能按流体类型及标签排液，多个罐装相同流体时无法强制指定实际出液罐。 |

操作受服务器区块加载状态、OC2 所有者、伪玩家交互事件和外部库存的 `isUseableByPlayer` 限制。受保护的机器可能需要允许配置中的伪玩家访问。查询优先选择方块上的设备，找不到时才查找同格实体。双箱检查两个半箱，地面拾取尊重物品归属、拾取延迟和 Forge 拾取事件。

## 转运器速率

OC1 的 `getFluidTransferRate()` 优先读取转运器物品上的非负整型标签 `oc:fluidTransferRate`，放置和拆下时保留该值。未指定时读取原生 OC 的 `misc.transposerFluidTransferRate`。没有 OC 或旧版 OC 缺少这一设置时，沿用 OC 1.12.68-GTNH 的默认值 16000 L/s。

速率为 0 时禁止 OC1 的 `transferFluid`。速率为正时，兼容层在搬运后等待 `floor((实际转移量 / 速率 - 0.05) × 20)` 刻，结果小于 1 则立即返回。等待发生在当前客体程序中，不占用服务器线程。原生 OC2 的 `moveFluid` 保持独立，其他脚本可以继续使用。

## 容器与流体罐

`getContainerLevelInSlot`、`getContainerCapacityInSlot`、`getFluidInContainerInSlot` 读取物理槽中单件容器的信息。Java 回调对非容器的液位和容量返回 -1，对空容器和非容器的内容返回空值。1.7.10 的空静态容器用水查询容量，不接受水时可能得到 0。

`transferFluidFromTankToContainer`、`transferFluidFromContainerToTank` 和 `transferFluidBetweenContainers` 每次各取一件参与交换的容器。Java 回调返回实际转移的 mB 数，输出槽 -1 表示自动选择。静态容器必须能按 Forge 注册表完整装入和排出，且往返后物品与标签一致。动态容器按 `IFluidContainerItem` 模拟，在副本上实际操作并核对液量，再检查所有输出槽的容量。可共用库存，两个输入不能指向同一物理槽。自动选择时优先将单件容器放回原位，指定输出槽有优先权。

## 回退与边界

`Items` 以写入前后的实际槽位数量增量结算，兼容 GT5U 写入时统一矿辞物品。零数量配置栈不能作为物资转出或被合并覆盖。`Fluids` 先模拟排液和接收，再按可接受量提交。世界流体按整桶处理，炼药锅按完整水位变化处理。

目标只接收一部分时先向来源退回剩余物。转运器在原容器拒绝回退时用 `transposerItems` 或 `transposerFluid` 暂存，后续同类转运先交付暂存量。如果容器已排空而目标罐只接受部分液体，暂存剩余液体，输出排空后的容器。应先使用普通物品和流体转运清空暂存，再进行新的容器交换。Forge 的库存与流体接口没有跨容器原子事务。第三方处理器若在写入后隐藏实际变化、立即消费物品或抛出异常，无法保证完全回滚。

1.7.10 原版告示牌只能修改正面。当前 Et Futurum 版本提供蜂箱和堆肥桶适配所需的方块，没有上游的自动合成器和讲台设备。

## 本地对照

- `tmp/oc2-1.21.1/common/src/main/java/li/cil/oc2/common/blockentity/ComputerBlockEntity.java` 与 `entity/Robot.java`
- `tmp/oc2-1.21.1/gametest/common/src/main/java/li/cil/oc2/gametest/EntityCapabilityTests.java` 与 `CapabilityAdapterTests.java`
- `tmp/oc2-1.21.1/common/src/main/resources/data/oc2/item_tag_filters/minecraft/common.json` 与 `oc2/storage.json`
- `tmp/oc2-1.21.1/gametest/common/src/main/java/li/cil/oc2/gametest/RPCTypeAdapterTests.java` 和 `build/rfg/minecraft-src/java/net/minecraft/enchantment/Enchantment.java`
- `tmp/oc2-1.21.1/common/src/main/java/li/cil/oc2/common/blockentity/TransposerBlockEntity.java`
- `tmp/oc2-deps/oc-1.12.68-src/li/cil/oc/server/component/traits/InventoryTransfer.scala` 与 `WorldInventoryAnalytics.scala`
- `tmp/oc2-deps/oc-1.12.68-src/application.conf` 的 `transposerFluidTransferRate` 与 `li/cil/oc/common/item/data/TransposerData.scala`
- `tmp/oc2-deps/oc-1.12.68-src/li/cil/oc/server/component/traits/FluidContainerTransfer.scala` 与 `WorldFluidContainerAnalytics.scala`
- `build/rfg/minecraft-src/java/net/minecraftforge/fluids/FluidContainerRegistry.java` 与 `IFluidContainerItem.java`
- `tmp/oc2-deps/oc-1.12.68-src/li/cil/oc/util/InventoryUtils.scala` 与 `FluidUtils.scala`
- `tmp/GT5-Unofficial-5.09.54.264/src/main/java/gregtech/api/metatileentity/BaseMetaTileEntity.java`
