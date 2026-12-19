# 进阶锅炉与无线蒸汽网络

在[离线预览](preview.html)中选择锅炉，可以分层查看建造图、试摆仓室和调整运行参数。加工机与锅炉共用 [MTSteamMultiBlockBase](../../src/main/java/com/MessTech/common/machine/steam/MTSteamMultiBlockBase.java)。下文的蒸汽量均以普通蒸汽的升数计。

## 从第一台锅炉到无线供汽

1. 在工作台制作[蒸汽组装机](design.md#供汽与制作)，组装进阶青铜锅炉控制器。准备 7 格宽、5 格深、8 格高的空间，控制器放在正面正中、自下数第 2 层。
2. 按图放置 35 个燃烧室、41 个管道方块和 109 个外壳。每装一个仓室就少用一个外壳。全部外壳位通用，底部燃烧室和塔内管道保留原位。不需要维护仓。
3. 至少装一个输入仓供水或蒸馏水。固体燃料走蒸汽输入总线或普通输入总线，液体燃料走输入仓。建议水与液体燃料分仓。
4. 默认实体输出，可装蒸汽输出仓从正面接管，或装蒸汽上行仓存入仓室所有者的网络。选择 GUI 的无线输出后，锅炉向控制器所有者的当前网络直接记账，无需安装输出仓或上行仓。切换时已存在仓内的蒸汽仍由原仓处理。
5. 用 `/mt_steam_network display` 查看余额。下行仓可直接装在 GT 流体输入位，也可以在外部通过管道抽汽。上行仓既可放在 GT 流体输出位，也可独立接管。

## 结构、产量与燃料

| 机器 ID | 档位 | 外壳 | 管道和燃烧室 | 固体燃料最低燃烧时间 | GT 燃烧时间系数 |
|---|---|---|---|---:|---:|
| 32520 | 青铜 | 镀铜砖块 | 青铜 | 480 tick | 2 |
| 32521 | 钢 | 脱氧钢机械方块 | 钢 | 1,200 tick | 1 |
| 32522 | 不锈钢 | 洁净不锈钢机械方块 | 钢 | 2,400 tick | 0.5 |
| 32523 | 钛 | 加强钛机械方块 | 钛 | 4,800 tick | 0.3 |
| 32524 | 钨钢 | 强化钨钢机械方块 | 钨钢 | 19,200 tick | 0.15 |

五档均只产普通蒸汽。钛和钨钢按原锅炉的普通蒸汽等价值确定速率，保留 GT5U 高阶大型锅炉燃料白名单。不锈钢为新增中间档，取钢和钛基础速率的几何平均值，复用钢管道方块和钢燃烧室。

| 材料 | 基础产量（L/t） | 4 档产量（L/t） | 依据 |
|---|---:|---:|---|
| 青铜 | 2,880 | 8,640 | 原版 480 EU/t × 2 × 3 |
| 钢 | 7,200 | 21,600 | 原版 1,200 EU/t × 2 × 3 |
| 不锈钢 | 14,400 | 43,200 | 新增档，钢的 2 倍 |
| 钛 | 28,800 | 86,400 | 已确认普通蒸汽等价值 |
| 钨钢 | 115,200 | 345,600 | 已确认普通蒸汽等价值 |

节流可在 0–25 档之间循环，控制器内 1–25 号集成电路优先，取出后恢复手动设置。青铜、钢和不锈钢每档减少 150 L/t，钛和钨钢每档减少 450 L/t。节流后基础值最低 150 L/t，再乘超频倍率。锅炉设置从下一次产汽结算生效。

| 锅炉超频 | 关闭 | 1 档 | 2 档 | 3 档 | 4 档 |
|---|---:|---:|---:|---:|---:|
| 产汽速率相对基础值 | 1× | 1.5× | 2× | 2.5× | 3× |
| 燃料消耗速率相对基础值 | 1× | 3× | 4× | 5× | 6× |
| 每份燃料总产汽量相对 GT5U | 5× | 2.5× | 2.5× | 2.5× | 2.5× |

- **燃料**　优先读取 GT 大型锅炉配方池中的液体燃料，每份 1,000 L。固体燃料沿用 GT 的燃烧时间换算和余数累计。燃料按基础档可产汽量保存，关闭超频时总量为对应原锅炉的 5 倍。基础速率为原版的 3 倍，所以满速持续时间约为原版的 5/3。超频时每产出 1 L 消耗 2 L 的基础额度，切档保留余量。
- **用水**　1 L 水或蒸馏水可产 160 L 普通蒸汽，未用完的额度留给后续生产。满速钨钢锅炉四档超频需要 2,160 L/t 水。
- **供水排查**　界面的“检测到水”是上次运行检查时、扣水前的总量。普通输入仓、蓄水仓和 Debug 输入仓中的 `water` 与 `ic2distilledwater` 按注册名合计，附带的 NBT 不影响识别。“耗水”只统计实际扣除量。缺燃料时即使有水也显示 0 L/t。钛和钨钢锅炉可在输入总线放入固体超级燃料或魔法超级燃料，或另用输入仓提供每份 1,000 L 的白名单液体燃料。钨钢锅炉关闭超频、节流 0 档时，满速产汽 115,200 L/t 对应耗水 720 L/t。
- **输出**　单次只向选定的目的地交付。实际产量受剩余燃料、水量和输出空间限制。缺水或堵塞时暂停，恢复后继续。控制器在 NBT 中保存节流、超频、无线开关、燃料和水量余数。

## 制作与仓室

以下新配方均使用 LV 组装机，基础耗时 30 秒，完整用量见[制作配方](../../src/main/java/com/MessTech/common/machine/steam/MTSteamRecipes.java)。

- 青铜控制器需要小型燃煤锅炉、青铜燃烧室、青铜管道方块，以及加工机共用的青铜板、青铜齿轮、青铜框架和镀铜砖块。
- 后四档依次消耗上一档控制器。每档各用 2、4、6、8 个脱氧钢机械方块、钢管道方块、钢燃烧室、钢框架和钢齿轮，另加两倍数量的钢板。对应高级材料用于建造锅炉本体。
- 蒸汽输出仓（32527，1,000,000 L）用蒸汽仓、青铜管道方块、铜板和镀铜砖块制作。
- 两种无线仓室正面使用 GT 彩虹无线贴图，均需红石块、金块、黑曜石、钢框架和青铜管道方块。上行仓以蒸汽输出仓为基础，下行仓以大型蒸汽输入仓为基础。

### 上行和下行

蒸汽上行仓（32528，2,147,483,647 L）继承 GT 流体输出仓。机器的输出空间检查和模拟填充不会增加网络余额。实际输出先进入仓内，服务端在网络成功入账后清空对应的本地流体。按以下比例单向换算，锅炉直连无线网络时不经过此换算。

| 输入 1 L | GT5U 流体 | 记入无线网络 |
|---|---|---:|
| 普通蒸汽 | `steam` / `ic2steam` | 1 L |
| 过热蒸汽 | `ic2superheatedsteam` | 100 L |
| 致密超临界蒸汽 | `Materials.DenseSupercriticalSteam.mGas` | 1,000 L |

普通超临界蒸汽不在接收范围内。满仓致密超临界蒸汽可上传 2,147,483,647,000 L。

蒸汽下行仓（32529，1,000,000 L）启用时首次加载及每 20 tick 补汽一次，从当前网络扣除仓内缺口与网络余额中的较小值。只按 1∶1 取普通蒸汽，无法反向兑换。持续满额补给时，平均每仓最多 50,000 L/t。装在加工机上视作巨型蒸汽输入仓，压模机和组装机封顶 MV，其余 18 台含电路组装机封顶 HV。

下行仓继承 GT 流体输入仓，外部管道不能向它灌入其他流体。普通 GT 多方块可以将仓内蒸汽作为配方原料。MessTech 蒸汽加工机将其作为动力仓，不重复计入工艺输入。GT5U 5.09.54.264 的蒸汽多方块通过[兼容补丁](../../src/main/java/com/MessTech/common/mixin/late/MixinSteamMultiBlock_Downlink.java)接受下行仓替代原蒸汽仓，保留原机的配方等级限制。仅接受特定仓室的其他模组机器仍取决于各自的结构规则。

## 网络和权限

每个存档独立，跨维度共享。主世界的 `messtech_wireless_steam` 存储以 UUID 标识的网络、成员关系和 `BigInteger` 升数。和 GT 无线 EU、无线 ME 各自独立。玩家默认使用自己的网络。加入共享网络后个人余额保留，已放置机器跟随所有者切换，已经下载到仓内的蒸汽不会转回网络。

| 命令 | 功能 |
|---|---|
| `/mt_steam_network display [玩家]` | 查询玩家所在网络和储量 |
| `/mt_steam_network join [玩家] <网络所有者>` | 切换到指定网络，目标为自己时恢复个人网络 |
| `/mt_steam_network add <玩家> <增减升数>` | 增减目标网络余额，禁止透支 |
| `/mt_steam_network set <玩家> <非负升数>` | 直接设定目标网络余额 |

普通玩家可查询自己，用 `/mt_steam_network join 自己的玩家名` 退出共享。查看他人、加入其他网络、调整成员或余额需要命令权限等级 2。玩家参数接受在线玩家名或完整 UUID。控制台需要显式给出玩家。升数填整数，不带单位或分隔符。网络所有者有成员时，需先迁出成员才能切换网络。

例如，管理员用 `/mt_steam_network join Alice Bob` 让 Alice 使用 Bob 所在的网络。随后执行 `/mt_steam_network add Alice 1000000` 给该共享网络补入 1,000,000 L。Alice 用 `/mt_steam_network join Alice` 退出后，个人余额恢复可用，共享余额留在原网络。

## 蒸汽能源护目镜

在 LV 组装机中放入玻璃板、青铜板、铜板各 2 件，皮革、金锭、红石块各 1 件，基础耗时 30 秒。右键装备到空闲饰品槽，也可以手动放进通用饰品槽。不需要绑定兰波顿电容库。

佩戴后，屏幕右下角显示当前无线蒸汽网络的储量、最近 5 分钟折线，以及 5 分钟和 1 小时的净变化和平均流量。净变化按窗口内最后一次余额减去第一次余额计算，平均流量按实际经过的服务器 tick 数折算为 L/t。正数表示净存入，负数表示净取出。只有一个样本时，暂不估算流量。

首次佩戴和更换网络时由服务端发送余额，之后每 100 tick 发送一次。客户端只保存当前佩戴期间的历史，切网、摘下、卸载世界或断线后清空。余额超过 28 位时以科学计数法显示，原始采样和差额计算保留整数精度。界面参考 GT5U 的 `ItemPowerGoggles` 和 `SimplePowerGogglesRenderer`。

对应实现见[物品与配方](../../src/main/java/com/MessTech/common/machine/steam/MTSteamGoggles.java)、[服务端采样](../../src/main/java/com/MessTech/common/machine/steam/MTSteamGogglesSync.java)、[历史计算](../../src/main/java/com/MessTech/common/machine/steam/MTSteamGogglesHistory.java)和[仪表盘](../../src/main/java/com/MessTech/common/machine/steam/MTSteamGogglesHud.java)。

## 实现与核对

- [锅炉材料和结构](../../src/main/java/com/MessTech/common/machine/steam/MTSteamBoilerTier.java)、[速率与结算公式](../../src/main/java/com/MessTech/common/machine/steam/MTSteamBoilerMath.java)、[进阶锅炉](../../src/main/java/com/MessTech/common/machine/steam/MTSteamBoiler.java) 对照 GT5U 5.09.54.264 的 `MTELargeBoilerBase`、四档子类和 `LargeBoilerFuelBackend`。
- [存档](../../src/main/java/com/MessTech/common/machine/steam/MTSteamNetworkSavedData.java)、[命令](../../src/main/java/com/MessTech/common/machine/steam/MTSteamCommand.java)、[上行](../../src/main/java/com/MessTech/common/machine/steam/MTSteamWirelessUploadHatch.java)、[下行](../../src/main/java/com/MessTech/common/machine/steam/MTSteamWirelessDownloadHatch.java) 对照 GT5U 的 `WirelessNetworkManager`、`WirelessEnergyHatchManager` 和 `GTPostLoad`。
- [单元测试](../../src/test/java/com/MessTech/common/machine/steam/)覆盖全档位、切档、部分输出耗水、共享网络、精确余额和 NBT 往返。游戏内还需实测结构成型、GUI、管道吞吐、跨维度供汽、区块重载和多人权限。
