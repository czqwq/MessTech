# OC2 声卡与机器音效

## 开机与试音

关机后把 OC2 声卡装进 RISC-V 电脑的扩展槽。开机进入 OpenOS II，在 Lua 中运行以下两行。建议先调低客户端的唱片音量。

```lua
local card = assert(require("devices"):find("sound_card"))
print(card:beep(440, 200))
```

返回 `true` 表示服务端已接受该请求。没有听到声音时，请检查主音量、唱片音量和玩家与电脑的距离。多人共用服务器时，还应查看服主配置的声卡带宽。Z80 和 CP/M 没有这个音频设备。Computronics 的原生声音卡走[原生 OC 联动](computronics.md)。

[SoundCards.Controls](../../src/main/java/li/cil/oc2/sound/SoundCards.java) 提供三个 Lua 方法。

| 方法 | 用途 |
| --- | --- |
| `card:beep(hz, ms)` | 播放 20 至 2000 Hz、50 至 5000 毫秒的单音。OC1 兼容环境的 `computer.beep` 使用秒作时长单位。 |
| `card:play(bus:blob(samples), rate)` | 提交 G.711 μ-law 单声道字节串。这里的 `bus` 是 `require("devices")`，一次可传 1 到 `math.floor(rate / 4)` 个样本。 |
| `card:stop()` | 停止当前蜂鸣，清空尚未发送的音频，通知已接收声音的附近客户端释放该流。正在持续写入的客体程序仍可产生新音频。 |

前两个方法在声卡忙时返回 `false`。参数超出范围会报错。客户端预缓冲期间仍可能有音频尚未播放。

## 客体音频格式

[VirtIOSoundDevice](../../src/main/java/li/cil/sedna/device/virtio/VirtIOSoundDevice.java) 支持 11025 Hz 和 22050 Hz 的单声道。OpenOS II 在第一张卡上提供下列三个固定为 11025 Hz 的设备。

| 路径 | 每个样本 |
| --- | --- |
| `/dev/dsp` | 8 位无符号 PCM |
| `/dev/dspW` | 16 位有符号小端 PCM |
| `/dev/audio` | 一个 μ-law 字节 |

符合第二行格式的裸音频可以直接用 `cat sound.raw > /dev/dspW` 播放。WAV 文件要先去掉容器头，压缩音频需要先解码。Linux 的设备名和自动重采样能力取决于客体驱动。

## 多人播放与释放

- [Config](../../src/main/java/li/cil/oc2/Config.java) 中的 `admin.network.soundCardAverageMaxBytesPerSecond` 默认每秒 96 KiB，设为 0 停止发送声卡音频。[SoundBudget](../../src/main/java/li/cil/oc2/sound/SoundBudget.java) 对每个听众单独结算音频和包头，首次发送时同时预留停止通知的额度。
- [SoundCards](../../src/main/java/li/cil/oc2/sound/SoundCards.java) 每个服务端 tick 最多发送 4 路普通音频，听众必须在同一世界、距离机箱中心不超过 32 格。各卡和各听众依次轮转。停止通知独立于普通发送次数。无人收听时蜂鸣计时继续前进。
- [SoundStream](../../src/main/java/li/cil/oc2/sound/SoundStream.java) 每张卡保留最近最多 250 毫秒音频，带宽暂时不足时允许分段发送。缓冲满时用新数据覆盖旧数据，超过 250 毫秒没有写入的残留样本会丢弃。网络持续过载时仍可能听到间断。
- [SoundPlayer](../../src/main/java/li/cil/oc2/client/sound/SoundPlayer.java) 允许同时播放 4 路声卡流。播放完毕的空闲通道可提前让给新卡。[PlaybackStream](../../src/main/java/li/cil/oc2/client/sound/PlaybackStream.java) 预缓冲 150 毫秒，队列上限为 750 毫秒且最多 32 个缓冲。短音也会在等待结束后播放。空闲 2 秒后回收，单人暂停时保留声音。
- 世界卸载时主动停止机箱风扇和声卡流。声音引擎重载后，旧 OpenAL 上下文中的编号作废，避免误删其他音源。机箱风扇和[介质读写音效](../../src/main/java/li/cil/oc2/sound/MachineSounds.java) 使用方块音量。随包的 18 个 OGG 文件均为独立合成的声音。

## 核验范围

[SoundStreamTest](../../src/test/java/li/cil/oc2/sound/SoundStreamTest.java) 覆盖 μ-law、限流、跳过发送时的时长、分段与停播。[VirtIOSoundTest](../../src/test/java/li/cil/oc2/sound/VirtIOSoundTest.java) 直接驱动 Sedna 的控制队列和发送队列。

移植期间还用 2 MiB 的 OpenOS II 客体核对了三个设备各 512 个样本，用 OpenAL Soft 静音后端检查过暂停、恢复、声源耗尽和上下文重建。多人轮转使用模拟世界和真实 Netty 编解码。实际游戏中的听感和多人联机延迟仍需实测。
