# 末影源质导管

## 源码与集成

参考 tmp/EnderIO-master/src/main/java/crazypants/enderio/conduit/ 中的 AbstractConduit、
AbstractItemConduit、AbstractConduitNetwork、TileConduitBundle、Offsets、BaseSettingsPanel、TabFactory，
以及 tmp/thaumcraft-src/src/thaumcraft/api/aspects/IEssentiaTransport.java 与 TC4 的 TileTube / TileJarFillable。

实现位于 common/conduit/。MTEssentiaConduits 负责注册与配方；MTEnderEssentiaConduit 是独立类型，
以类名由 EIO 原生 NBT 机制重建。仅在同时加载 EnderIO / Thaumcraft 时注册。
dependencies.gradle 按 EIO 自身声明补充 Mekanism / Immibis Microblocks 的 compileOnly API，
用于解析 IConduitBundle 的父接口，不增加运行时必装模组。
MixinConduitBundle_Essentia 让导管束通过 TC4 的 IEssentiaTransport 接口被原生源质设备识别；
MixinConduitOffsets_Essentia 使用 EIO 预留的第八个位置，与已有七类导管共存；
客户端 MixinConduitTabFactory_Essentia 添加输入/输出设置页。自定义 MTEssentiaConnectionPacket
避开 EIO 仅包含原生类型的 ConTypeEnum，并在服务端线程校验当前容器、坐标、方向及编辑权限。
数据包同时传递该面的模式、输入/输出通道颜色、红石设置和两个固定 8 格的过滤器，
服务端校验枚举范围并解析已注册源质。客户端 MixinGuiExternalConnection_Essentia
只在同时加载 NEI 时接入 EIO 的 handleDragNDrop；仅处理当前源质导管页和有效过滤槽内的拖拽。

## 传输规则

- 数值源自 MTEnderEssentiaConduit.MAX_EXTRACT_PER_TICK=64：整张连通网络每个世界 tick
  最多从外部抽取 64 点源质，所有源质种类、输入端和通道共用这一个预算。移除每秒 8 种以及
  每种每秒 64 点的限制。按 20 tick/秒计算，理论上限为 1280 点/秒（游戏卡顿时按实际 tick 计时）。
  MTEssentiaConduitNetwork.extractionAllowance 在每个世界 tick 首次查询时汇总 extractionTick
  匹配的成员记录，成员加入或读取存档时使缓存失效。只有成功入网才扣减剩余额度并更新入口记录，
  空闲时无需逐根写回零值。主动 takeEssentia 与 TC 设备向导管 addEssentia 共用入口预算。缓存出网不重复扣除抽取预算，
  因而旧缓存可在某个 tick 集中交付；该限制是抽取上限，不是缓存交付上限。
- 默认端口为 INPUT，GUI 勾选提取、不勾选加入，与 EIO 流体导管一致。支持输入、输出、双向及禁用。
  扳手重新启用禁用端口时也使用此默认模式；NBT 中明确保存的连接模式仍按原值读取。
  输入端吸力为 SUCTION=128；输出端吸力为 0。双向端以邻居吸力决定流向，低于 128 的邻居作来源。
- 网络使用 IEssentiaTransport 操作，IAspectContainer 只用于枚举多种源质和读取数量，不直接修改容器。
  输入检查 canOutputTo / 源质存量 / 最低吸力，输出检查 canInputFrom / 正吸力 / 吸力类型 / 容器种类限制，实际以接口返回量结算。
  TC4 的 TileTubeFilter 通过 IAspectContainer 暴露过滤类型，其 doesContainerAccept 恒为 false。
  对该管道按 aspectFilter 和吸力类型匹配，通过继承自 TileTube 的传输接口交付。
- 每根导管暂存 BUFFER_CAPACITY=512 点，总容量在所有种类和通道间共享，无独立种类数量上限。
  目标拒收的余量不销毁；缓存及本 tick 抽取记录写入 NBT，拆下导管时也随物品保存，放置恢复。
  每条缓存记录包含源质和通道颜色，变更端口颜色不会给已有缓存改色；旧版无颜色记录迁移到绿色。
  EIO 先解除导管与导管束的关联，再生成掉落物。onRemovedFromBundle 记录拆除时间，使已清空缓存的导管
  在同 tick 拆装时也能保留抽取记录。合并或重建网络时按成员本 tick 已用总量扣减额度，最低为零。
- 每 tick 轮换导管、输入面和源质遍历起点，避免持续优先第一个输入和源质。
- 源质只在已加载的相邻区块查询；不强加载区块。可用 EIO 扳手断开/连接导管。

## 端口控制与源质供应器

- 输入、输出各有独立的 16 色通道按钮，默认均为 DyeColor.GREEN，与 EIO 末影流体导管相同。
  源质进入导管时按输入颜色标记，只能从相同输出颜色的端口离开；需求发现与 TC 主动抽取也按颜色
  隔离。MTEssentiaConduitRenderer 复用 EIO ConnectionModeGeometry 和原版箭头贴图，在本导管
  独立偏移处绘制对应颜色的输入/输出箭头。通道颜色与抽取红石信号颜色互相独立。
- MTEssentiaPortSettings 保存每面独立设置。红石控制与 EIO 流体导管一样控制抽取（INPUT），
  支持始终开启、有信号开启、无信号开启、从不开启；默认 ON（收到信号工作），与 EIO 流体导管一致。
  NBT 未保存 redstone 时使用默认值，已保存的有效红石模式保持原值。
  MTEnderEssentiaConduit.inputEnabled 使用同束红石导管所选颜色；仅红色额外接受方块外部红石信号，
  与 AbstractLiquidConduit.autoExtractForDir 的信号来源一致。网络只遍历 EIO 外部连接进行传输。
  始终开启和从不开启跳过信号查询。MTLoadedRedstone 在区块边缘对弱充能、强充能和红石线的邻接查询
  逐个检查加载状态，仍接收已加载一侧的红石信号。OUTPUT 交付不受抽取红石模式限制。
- 输入和输出各有 FILTER_SIZE=8 格独立黑白名单；空列表允许全部。非空白名单仅允许所列类型，
  黑名单拒绝所列类型。GUI 沿用 EIO in_out_settings 背景、双栏、按钮位置、原生槽位和玩家背包。
  左侧为输出过滤，右侧为抽取过滤；每侧保留 8 格，按 5+3 两行排列。删除内置源质列表和分页。
  将 NEI 的 Aspect Recipe Index 源质图标拖入过滤槽即可标记（ItemAspect.getAspect）；
  也接受只含一种源质的 IEssentiaContainerItem。拖拽只清除 NEI 拖拽副本，不消耗真实物品。
  持物左键标记、空手左键或右键清空；非法物品和槽位之外的拖拽不修改过滤器。
  绘制源质图标时保存并恢复 GL 启用、颜色及混合状态，避免 TC UtilsFX.drawTag 开启光照后使后续槽位变暗。
  界面和空槽提示共用“从 NEI 拖入源质以标记”。
  MTEssentiaConduitNetwork 和 TC 桥接的 addEssentia/takeEssentia/getEssentiaType 都检查对应过滤，
  拒收时缓存保留。设置随方块 NBT 保存并参与 EIO 导管探测器的设置复制/粘贴。
- ThE 参考：tmp/thaumicenergistics-src/thaumicenergistics/common/tiles/TileEssentiaProvider.java。
  getEssentiaType/getEssentiaAmount 从相邻设备的 getSuctionType 取得查询类型；旧桥接始终返回 null，
  因而读不到供应器库存。现在 MTEssentiaConduitNetwork.demand 收集输入白名单、输出白名单及
  同色下游设备的吸力类型；每次查询/抽取期间通过 request/suctionType 向供应器提供确切源质类型，
  无活动查询时也轮换公布可接收的需求类型，支持经原生 TC 管道传播需求。仍经 IEssentiaTransport
  读库存和抽取，不绕过 ME 存储/电力/合成逻辑。
- 与原生 TC 管道相同，供应器需要明确类型：可设输入/输出白名单，或连接贴标签/已有源质的罐子等
  有具体吸力类型的下游设备。只有空白罐子且所有白名单为空时不会凭空请求源质。不会枚举并请求
  全部注册源质，以免 ThE 的 getEssentiaAmount 对缺失源质调用 orderSomeEssentia，触发无关自动合成。

## 配方与资源

MTEssentiaConduits.recipes()：组装机，集成电路 4，HV（TierEU.RECIPE_HV），200 tick（10 秒）；
输入 TC4 ConfigBlocks.blockTube metadata 0 ×4、EnderIO.itemLiquidConduit metadata 2 ×1，
输出 MessTech:enderEssentiaConduit ×1。没有额外流体。

中文原料名称取自 Translation-GTNH：源质管道、末影流体导管。
以 tmp/EnderIO-master/src/main/resources/assets/enderio/textures/ 的原生末影流体导管为基础改图：
items/itemLiquidConduitEnder.png → textures/items/ender_essentia_conduit.png（24×24）；
blocks/liquidConduitCoreEnder.png → textures/blocks/ender_essentia_conduit_core.png（24×24）；
blocks/liquidConduitEnder.png → textures/blocks/ender_essentia_conduit.png（32×640，20 帧），
并保留原版 .mcmeta 动画节奏。保留 EIO 金属框、玻璃和高光，改为紫色并在核心加源质星标。
MTEssentiaConduitClient 为物品注册与 EIO 相同的 ItemConduitRenderer，以立方体绘制图标和手持模型。
tmp/ender-essentia-eio-preview.png 为原图/改图对比，不是游戏内截图。中英文名称及说明同步更新。

## 验证

编译按 AGENTS.md 授权后执行本地 gradlew，使用现有本机 Gradle 缓存；不复制 Gradle home / wrapper。
初版检查：gradlew.bat --gradle-user-home D:/gradle_cache spotlessApply compileJava，
BUILD SUCCESSFUL（4m 21s）。初次编译暴露的两项可选 API 缺失已通过上述 compileOnly 依赖修正。
端口红石控制、过滤与供应器兼容修复：授权后执行
gradlew.bat --gradle-user-home D:/gradle_cache --offline spotlessApply compileJava，
BUILD SUCCESSFUL（52s）；使用现有缓存离线完成，未新增验证 harness。git diff --check 通过。
通道颜色、NEI 拖拽、64 点/tick 抽取与 EIO 外观调整：授权后执行
gradlew.bat --gradle-user-home D:/gradle_cache --offline spotlessApply compileJava，
BUILD SUCCESSFUL（50s），git diff --check 通过。已检查贴图对比预览。
过滤槽变暗修复与提示精简：授权后以相同离线命令执行 spotlessApply compileJava，BUILD SUCCESSFUL（51s）。
默认连接/红石模式与 EIO 对齐：授权后以相同离线命令执行 spotlessApply compileJava，BUILD SUCCESSFUL（2m 9s）。
尚未进行游戏内摆放、端口 GUI、多种源质路由、区块重载和贴图渲染验证。
