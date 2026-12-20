# 样板与自动合成

在样板终端上槽放入空白样板，设置配方后写入。下槽已有编码样板时，写入会更新该样板。手持编码样板潜行对空右击可以清除配方。样板终端内的配方格只记录资源信息，实际投入由自动合成仓向网络申请。

## 两类样板

- **合成样板**保留 3×3 格的位置和空格，每个非空格使用一个物品。服务端用当前世界的 `CraftingManager.findMatchingRecipe` 计算结果。自动合成仓读取时重新计算，结果的物品、元数据、NBT 或数量变化均会使旧样板失效。改配方后请重新写入。
- **加工样板**在输入和输出两侧各保存最多 81 格。每格上限为该物品的最大堆叠量或 64 桶流体。相同的预期产物按资源汇总。请将自动合成仓朝向加工设备，将实际产物经输入总线送回网络。样板中的输出只表示任务等待收回的资源。

默认按物品或流体的完整标识匹配。启用模糊匹配时，仅为可堆叠、无损耗、无 NBT 的物品查找矿物词典替代品。合成样板会验证所有已接纳的替代组合，要求产物和容器返还一致。加工样板额外要求 GT 统一规则中的前缀、材质和材质量均相同，并排除统一黑名单。机器自身对特定物品的限制仍需查看其配方。流体始终精确匹配。

## 兼容边界

- 桶、模具和工具的返还使用 Forge 的 `hasContainerItem(ItemStack)` 与 `getContainerItem(ItemStack)`。消耗后的工具若仍可用，会保留新的损耗和电量。工具状态一旦变化，将无法再次匹配旧状态的精确输入。
- 自动合成使用上游固定的 `PatternLayout`。依赖玩家事件、动态修改输入、随机返还或每次生成不同 NBT 的配方不适合固定样板。1.7.10 没有上游的原版切石机和锻造台配方入口。
- 为控制大型整合包的查询成本，模糊匹配为每个输入最多保留 16 种选项，包含原物品。一个合成样板最多额外验证 32 次配方，超出预算的格子按精确输入处理。样板拒绝嵌套编码样板与超出旧版物品同步预算的数据。

## 实现依据

上游 `refinedstorage-common` 中的 `PatternResolver`、`ProcessingPatternState`、`PatternGridBlockEntity.createProcessingMatrixInputContainer` / `createProcessingMatrixOutputContainer`、`ItemResource.getProcessingPatternLimit` 和 `FluidResource.getProcessingPatternLimit` 定义样板语义与容量。旧版实现集中在 `legacy/craft/RSPattern.java` 和 `legacy/craft/patterns/`。其中 `PatternData` 约束物品数据、版本和格数，`PatternRecipes` 校验配方并处理返还，`PatternAlternatives` 验证替代组合。交互入口见 `legacy/matrix/GridMatrix.java`，存档中的旧任务由 `legacy/craft/RSTaskCodec.java` 恢复。
