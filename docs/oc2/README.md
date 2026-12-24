# OpenComputers II 移植版

OC2 随 MessTech JAR 发布。Forge 在 [`li.cil.oc2.OC2`](../../src/main/java/li/cil/oc2/OC2.java) 单独加载 `oc2`，物品、方块、实体、资源、网络通道和 `config/oc2.cfg` 均独立。内置中英文手册按本移植版重写，无需安装或合并 MarkdownManual。原生 OpenComputers、Computronics 和 ComputerCraft 按需安装。

**升级到 `1.1.0-mc1.7.10` 时请同步更新客户端和服务端。** 本版的文件卡传输增加了会话编号，机器人的硬件窗口增加工具槽。升级已有世界前建议备份存档和 OC2 存储目录。保留了原有的方块、物品和方块实体注册名。

## 快速启动

1. 创造模式在 OC2 物品栏选预装 OpenOS II 的电脑，放置后接电。生存模式用扳手右键机箱侧面打开硬件界面，在关机状态安装 RISC-V CPU、内存、RISC-V 固件闪存和写入 OpenOS II 的硬盘。制作方式见[配方](recipes.md)。
2. 空手潜行右键启动，普通右键打开终端。输入 `oc1` 进入 OC1 兼容环境，或用 `oc1 /home/demo.lua` 运行脚本。
3. 在兼容环境中执行以下代码，核对实际可见的组件。

```lua
local component = require("component")
for address, kind in component.list() do print(address, kind) end
```

普通 `lua` 使用 OpenOS II 自己的运行环境。`oc1` 兼容的是 OC1 用户程序常用的 Lua 模块和设备接口，原生 OC 的启动内核、磁盘镜像及旧版字节码不能直接使用。兼容范围与已知差异见 [Lua 说明](lua.md)。

Z80 机箱需将软盘驱动器背面接上设备总线，再插入 CP/M 系统软盘。机器人可用内置软盘槽。Sedna Linux 已内置，空白大型硬盘与 RISC-V 处理器可直接刻录系统盘。预装 Linux 的机箱默认带两条 8 MiB 内存。使用 `root` 登录，密码为空。详见[镜像和存储](media.md)。

## 原生联动

- 已有 OC 节点的磁带机、聊天盒等使用原生 OC 线缆连至机箱。Computronics 的粒子卡、蜂鸣卡、噪声卡和声卡可插入电脑扩展槽。能耗开启时先使用 OC 网络电量，机箱 RF 可为本机卡补足差额。
- GT 机器、ME 控制器等依赖方块驱动时，用 OC2 总线和接口连接机箱的非正面与目标。实际可调用内容取决于整合包注册的 OC 驱动和目标方块。
- 机箱和机器人都可安装原生 OC 的三档数据库升级。机器人还能在四个模块槽中选装 Computronics 摄像头、聊天盒、雷达、变色和语音升级。它为受支持的升级建立私有 OC 网络，不接外部 OC 线缆。
- 默认开启主人保护和 OC 组件访问。外网、OC 远程电源控制和以太帧转发默认关闭。开启主人保护时，普通漏斗不能操作机箱硬件、外置软驱和闪存驱动器。相同主人的 OC2 转运器和机器人可以操作驱动器，目标机箱关机后还可更换硬件，仍需通过领地检查。

## 使用与维护

各项功能在 1.7.10 的实现范围、实际跑过的模组组合和仍需在整合包核对的项目见[移植与验证记录](port-status.md)。

| 需要做的事 | 说明 |
|---|---|
| 组装与供电 | [合成和 NEI](recipes.md) · [供电与充电](energy.md) · [设备总线](bus.md) |
| 操作机器 | [终端和键盘](terminal.md) · [投影仪](projector.md) · [声卡](sound.md) · [机器人](robot.md) |
| 存储与传输 | [介质及数据恢复](media.md) · [文件卡](filecard.md) · [脚本盘、9P 和重载命令](filesystem.md) |
| 连接其他设备 | [世界设备与转运器](world-devices.md) · [串口、网线与 ComputerCraft](serial.md) |
| 运行 OC1 程序 | [Lua 兼容层](lua.md) · [原生 OC 通讯及权限](opencomputers.md) · [Computronics](computronics.md) |
| 接入整合包机器 | [OC 方块驱动](drivers.md) · [GT、AE2、IC2 等联动](mod-compatibility.md) |
| 开发外设 | [第三方 API](api.md) · [RPC 与 MLAPI](rpc.md) · [虚拟机和固件](vm.md) |

## 来源

移植依据为 OC2 1.21.1 代码树。OC2、Sedna、Ceres、原生 OC 和客体介质的许可及来源保留在 `src/main/resources/META-INF/oc2/` 下，Terminus 字体的 OFL 文件随字体保存。手册按移植实现重写，音效使用独立合成的声音。
