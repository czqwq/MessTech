# OC2 与 Computronics

同时安装 OpenComputers 和 Computronics，开启 OC2 的 `allowOCComponents` 以及 Computronics 对应的 OC 功能。OC2 调用这两个模组提供的原生驱动，保留其配置、能耗和可见性限制。

- **外接设备**　将磁带机、聊天盒、雷达等接入机箱所在的原生 OC 网络，可直接相邻或使用 OC 线缆。只接 OC2 总线无法接入设备自带的 OC 节点。
- **内置卡**　普通机箱的第 11–14 槽可安装粒子卡、蜂鸣卡、噪声卡、声卡。启用耗电时，本地卡可使用机箱 RF。机器人升级、机架模块、伪装卡和爆炸卡不在此范围。存盘时若卡数据超过旧版 NBT 包限制，会优先丢弃超大的音频队列。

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

磁带单次读取上限为 128 KiB。声卡的 `sound.modes` 和 `sound.channel_count` 是属性。聊天盒的 `event.pull("chat_message")` 依次返回事件名、组件地址、发言者和消息。依赖完整 OC1 机器、机器人或终端的扩展仍可能无法使用。

## 验证范围

使用 OpenComputers 1.12.68-GTNH、Computronics 1.9.13-GTNH 和 AsieLib 0.7.2，在模拟宿主中调用了真实驱动，覆盖四种卡的挂载、扣能、地址保存与重装、磁带二进制读写与重新打开、聊天盒名称读写。粒子和蜂鸣检查到发包为止。尚未在游戏世界中验证实际播放、粒子显示、聊天事件和多人同步。另见 [OC 联动](opencomputers.md) 与 [Lua 兼容层](lua.md)。
