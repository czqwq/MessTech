# OpenComputers II 移植版

同一份 MessTech JAR 内由 `li.cil.oc2.OC2` 独立注册 `oc2`，方块、物品、实体、配置和资源均单独命名。1.7.10 使用 Forge 注册、网络和配置，以及本地双语手册。没有合入上游 ARR 前置。原生 OpenComputers 和 Computronics 由整合包按需提供。

## 快速启动

1. 创造模式在 OC2 物品栏选预装 OpenOS II 的电脑，放置后接电。生存模式用扳手右键打开硬件界面，在关机状态安装 RISC-V CPU、内存、RISC-V 固件闪存和写入 OpenOS II 的硬盘。制作方式见[配方](recipes.md)。
2. 空手潜行右键启动，普通右键打开终端。输入 `oc1` 进入 OC1 兼容环境，或用 `oc1 /home/demo.lua` 运行脚本。
3. 在兼容环境中执行以下代码，核对实际可见的组件。

```lua
local component = require("component")
for address, kind in component.list() do print(address, kind) end
```

OC1 用户空间接口和旧版 Lua 程序的兼容范围见 [Lua 说明](lua.md)。普通 `lua` 仍保留 OpenOS II 自己的运行环境。Z80 可配合 CP/M 介质使用。可选 Linux 根盘由服主放入 `config/oc2/media/`，详见[镜像和存储](media.md)。

## 原生联动

- 已有 OC 节点的磁带机、聊天盒等使用原生 OC 线缆连至机箱。Computronics 的粒子、蜂鸣、噪声、声音卡可插入电脑扩展槽。能耗开启时先使用 OC 网络电量，机箱 RF 可为本机卡补足差额。
- GT 机器、ME 控制器等依赖方块驱动时，用 OC2 总线和接口连接机箱的非正面与目标。实际可调用内容取决于整合包注册的 OC 驱动和目标方块。
- `config/oc2.cfg` 默认开启主人保护和 OC 组件访问。外网、OC 远程电源控制和以太帧转发默认关闭。机器人使用内部总线，没有机箱的原生 OC 节点。

参见[原生 OC 通讯与权限](opencomputers.md)、[Computronics](computronics.md)、[方块驱动](drivers.md)、[其他模组联动与检查范围](mod-compatibility.md)、[机器人](robot.md)、[世界设备](world-devices.md)、[第三方外设 API](api.md)和 [RPC](rpc.md)。

## 来源

移植依据为 OC2 1.21.1 代码树。OC2、Sedna、Ceres、原生 OC 和客体介质的许可及来源保留在 `src/main/resources/META-INF/oc2/` 下，Terminus 字体的 OFL 文件随字体保存。手册按移植实现重写，音效使用独立合成的声音。
