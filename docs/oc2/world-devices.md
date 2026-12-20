# OC2 转运器与世界设备

`li.cil.oc2.device.world` 负责总线查询、转运器和机器人共用的物品、流体操作。`device.vanilla` 负责熔炉、酿造台、信标、比较器、刷怪箱、告示牌、音符盒和唱片机等方块的回调。Et Futurum 的额外设备按模组存在性加载。

## 两套槽位语义

| 接口 | 编号和行为 |
|---|---|
| OC2 `getItemSlotCount`、`getItemStackInSlot`、`moveItems` | 按 `ISidedInventory.getAccessibleSlotsFromSide` 返回的顺序从 0 编号。单次最多移动一个来源栈到一个目标槽。三参数 `moveItems` 允许拾取或丢出掉落物。 |
| OC1 `getInventorySize`、`getStackInSlot`、`getAllStacks` | Lua 侧按原生库存物理槽从 1 编号，Java 侧从 0 编号。批量查询每页最多 64 槽，空槽为空表。 |
| OC1 `transferItem`、`swap` | 物理槽映射回对应侧面的可操作槽，检查提取、插入和目标类型限制。自动转运可以将一个来源栈分配到多个目标槽。安全交换要求两槽都有物品。 |
| OC1 `transferFluid` | `sourceTank` 沿用原生 OC 的 0 起始参数，缺省为 -1。Forge 1.7.10 只能按流体类型及标签排液，多个罐装相同流体时无法强制指定实际出液罐。 |

`WorldAccess` 将主机指向目标的方向取反，得到目标受操作的一面。操作受服务器区块加载状态、OC2 所有者、伪玩家交互事件和外部库存的 `isUseableByPlayer` 限制。受保护的机器可能需要允许配置中的伪玩家访问。双箱检查两个半箱，地面拾取尊重物品归属、拾取延迟和 Forge 拾取事件。

## 回退与边界

`Items` 以写入前后的实际槽位数量增量结算，兼容 GT5U 写入时统一矿辞物品。零数量配置栈不能作为物资转出或被合并覆盖。`Fluids` 先模拟排液和接收，再按可接受量提交。世界流体按整桶处理，炼药锅按完整水位变化处理。

目标只接收一部分时先向来源退回剩余物。转运器在原容器拒绝回退时用 `transposerItems` 或 `transposerFluid` 暂存，后续同类转运先交付暂存量。Forge 的库存与流体接口没有跨容器原子事务。第三方处理器若在写入后隐藏实际变化、立即消费物品或抛出异常，无法保证完全回滚。

## 本地对照

- `tmp/oc2-1.21.1/common/src/main/java/li/cil/oc2/common/blockentity/TransposerBlockEntity.java`
- `tmp/oc2-deps/oc-1.12.68-src/li/cil/oc/server/component/traits/InventoryTransfer.scala` 与 `WorldInventoryAnalytics.scala`
- `tmp/oc2-deps/oc-1.12.68-src/li/cil/oc/util/InventoryUtils.scala` 与 `FluidUtils.scala`
- `tmp/GT5-Unofficial-5.09.54.264/src/main/java/gregtech/api/metatileentity/BaseMetaTileEntity.java`
