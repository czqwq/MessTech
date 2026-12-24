# OC2 与 Computronics

同时安装 OpenComputers、Computronics 及其前置 AsieLib，开启 OC2 的 `allowOCComponents` 以及 Computronics 对应的 OC 功能。OC2 通过原生 OC 驱动调用设备，沿用服务器的扫描范围、消息距离、音量和能耗设置。

| 安装位置 | OC 组件名 | 使用方式 |
|---|---|---|
| 机箱外接 | `tape_drive`、`chat_box`、`radar` 等 | 放在机箱旁或通过原生 OC 线缆接入。仅接 OC2 总线无法接入设备自带的 OC 节点。 |
| 普通机箱第 11–14 槽 | `particle`、`beep`、`noise`、`sound` | 分别对应粒子卡、蜂鸣卡、噪声卡、声卡。仅本机可见。 |
| 机器人第 9–12 槽 | `camera`、`chat`、`radar`、`colors`、`speech` | 分别对应摄像头、聊天盒、雷达、变色和语音升级。机器人的私有 OC 网络仅服务自身升级。 |

机箱内置卡优先使用 OC 网络电量，开启 OC2 耗电时可用本机 RF 补足。外接设备需自行供电。关闭 OC2 耗电后，机箱上的卡仍受原生 OC 网络供电约束，机器人升级在私有网络上免耗电。启用 OC 的忽略能耗选项时沿用该选项。

## 在 Lua 中调用

将下例保存为 `/demo.lua`，运行 `oc1 /demo.lua`。读取磁带会推进磁头。

```lua
local component = require("component")
local address = component.list("tape_drive", true)()
if address then
  local tape = component.proxy(address)
  if tape.isReady() then print(#(tape.read(32) or "")) end
end
if component.isAvailable("beep") then
  component.beep.beep({[261.63] = 0.5, [440] = 0.5})
end
```

磁带支持直接写入 Lua 字符串，包括零字节和二进制内容。单次读取上限为 128 KiB，磁带标签最多占 24 KiB UTF-8 字节。声卡的 `sound.modes` 和 `sound.channel_count` 是属性。若保存的卡数据超过 1.7.10 物品同步包限制，会优先丢弃超大的音频队列。

机器人上可使用以下脚本测试升级。聊天升级的名字是 `chat`，方块聊天盒的名字是 `chat_box`。

```lua
local component = require("component")
if component.isAvailable("camera") then
  local camera = component.camera
  print(camera.distance(), camera.distanceUp(), camera.distanceDown())
end
if component.isAvailable("radar") then
  local players, reason = component.radar.getPlayers(4)
  if players then print(#players) else print(reason) end
end
if component.isAvailable("chat") then
  component.chat.setName("OC2")
  component.chat.setDistance(7)
  component.chat.say("Hello")
end
if component.isAvailable("colors") then
  local colors = component.colors
  local ok, reason = colors.setColor(0x24A1DF)
  if ok then print(colors.getColor()) else print(reason) end
end
```

- 摄像头正面测距跟随机器人朝向。雷达扫描可省略距离，显式传入时请使用正整数。原生驱动先按请求距离计费，再按服务器范围限制查找区域。
- 两种聊天盒的 `require("event").pull("chat_message")` 依次返回事件名、组件地址、发言者和消息。为给聊天包外层格式留出空间，名称和消息经过 JSON 转义后分别限制为 4 KiB 和 27 KiB。
- 聊天升级的名称、有效距离和语音升级的音量随物品保存。重新装入时会再次应用服务器的距离限制。语音合成还需 Computronics 自身的 TTS 服务可用，否则 `component.speech.say(text)` 会返回失败和原因。
- 变色升级由 Computronics 的 `enable.opencomputers.colorfulUpgrade` 开关控制。`component.colors.setColor(0x24A1DF)` 用 24 位 RGB 值给机身着色，`getColor()` 读取当前升级的颜色，`resetColor()` 将其恢复为默认值 `-1`。改色和重置按原生 `power.ocColorfulUpgradeColorChangeCost` 计费，颜色随物品保存在 `oc:data` 的 `computronics:color` 字段里。多枚升级同时生效时显示数值最大的 RGB 颜色。状态灯和发光核心独立显示。
- 依赖原生 OC 机器人内部接口的升级、机架模块、伪装卡和爆炸卡不在本地插槽支持范围内。

## 验证范围

在[Forge 世界联调](port-status.md)中，真实机箱使用了四种卡和外接磁带机。机器人同时安装摄像头、聊天、雷达和变色升级，连续调用雷达和聊天，实测测距、改色和重进世界。语音升级仅在下面的独立检查中加载。

使用 OpenComputers 1.12.68-GTNH、Computronics 1.9.13-GTNH 和 AsieLib 0.7.2，在模拟宿主中调用真实驱动。覆盖四种机箱卡及五种机器人升级的挂载、扣能、地址保存与重装，以及磁带二进制读写和重新打开、摄像头测距方向、聊天事件距离过滤、雷达扫描、聊天设置和语音音量重装。变色升级覆盖开关、能量不足、物品颜色持久化、多枚升级的显示优先级及卸下后的复原。粒子和音频检查到发包为止。世界查询和玩家由模拟对象提供，未验证真实世界中的渲染、播放、语音合成或多人同步。另见 [OC 联动](opencomputers.md) 与 [Lua 兼容层](lua.md)。
