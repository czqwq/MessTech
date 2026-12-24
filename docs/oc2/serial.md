# OC2 串口、外接终端与 ComputerCraft

## 接线与控制台

1. 手持串口卡打开设置。给卡指定一个地址，例如 `1`，启用准备连接的机箱面，然后在关机状态下装卡。
2. 在机箱相应的面和外接终端的背面各装一个 OC2 网络连接器。手持网线依次点击两个连接器。两端距离必须小于 16 格，路径应无遮挡。每个连接器最多接两根线，可用网络集线器分支。
3. 把终端地址设为另一个值，例如 `2`。各端使用相同波特率，默认 9600。地址范围为 0 至 254，255 保留给广播。未指定地址时会随机分配，排查无响应时先检查有无重号。
4. 开机后在内置控制台输入下表的切换命令。切换成功后，在外接终端输入恢复命令。

| 客机系统 | 转到第一张串口卡 | 恢复内置控制台 |
| --- | --- | --- |
| OpenOS II | `console /dev/ttyS1` | `console /dev/ttyS0` |
| CP/M | `STAT CON:=TTY:` | `STAT CON:=CRT:` |

终端只显示客机送到串口的数据。上述接线无需另装网卡或配置 IP。串口使用 OC2 网线上的广播帧，同一网段上的其他串口都能收到数据，源地址与自身相同的帧会被忽略。不同地址不能隔离流量。需要独占控制台时请单独布线。

同一机箱中的两张卡可以共用一个装有连接器的面。如果一张卡只启用顶面，另一张只启用东面，则要在机箱外把两个面的连接器连通。一个帧即使通过多条线路回到机箱，每张匹配的卡也只接收一次，发送卡不会收到回送。

## ComputerCraft 1.75

安装 ComputerCraft 后，可以把其中一端换成普通、高级或命令电脑。直接把 OC2 网络连接器贴在电脑上，连接器的底面朝着电脑。电脑在对应的一侧识别到 `oc2_serial_interface` 外设。这个接法不支持海龟和远程有线调制解调器。

最简单的回环检查是把电脑右侧连接器直接接到外接终端背面的连接器，终端设地址 1、波特率 9600。在电脑上运行下列 Lua 程序。终端收到 `ping` 后，在终端键入几个字符即可让电脑读到回传数据。

```lua
local side = "right"
assert(peripheral.getType(side) == "oc2_serial_interface")
local serial = peripheral.wrap(side)
serial.setAddress(2)
serial.setBaudRate(9600)
local sent = serial.write("ping\r\n")
print("queued", sent)

while true do
  local text, noise = serial.read()
  if text then
    print(text, noise)
    break
  end
  local _, source = os.pullEvent("oc2_serial_data")
  if source ~= side then print("other port", source) end
end
```

`oc2_serial_data` 的第一个参数为外设所接的侧名。一次通知可能对应多个字节，已有数据时可以直接读取。串口按字节传输，没有消息边界。

| Lua 方法 | 行为 |
| --- | --- |
| `write(data)` | 接受 UTF-8 字符串或从下标 1 开始、元素为 0 至 255 的连续数组。返回实际进入发送队列的字节数。队列满时返回 0，部分写入时稍后重试剩余内容。 |
| `read([n])` | 最多取 n 字节，省略 n 时取全部，返回 UTF-8 文本和其中被标记为帧错误的字节数。无数据时没有返回值。末尾不完整的字符保留到下次读取。 |
| `read(n, true)` | 返回字节数组和错误字节数。可用 `read(nil, true)` 读取所有字节。ComputerCraft 1.75 的字符串转换无法无损保留任意字节，二进制协议请搭配 `write({0, 255, 128})` 这种数组写法。 |
| `available()`、`clear()` | 查询已缓冲的接收字节数、清空接收队列。如果文本读取一直等不到完整字符，可按二进制读取余下的字节或清空。 |
| `getAddress()`、`setAddress(n)` | 查询或设置地址，n 为 0 至 254 的整数。 |
| `getBaudRate()`、`setBaudRate(n)` | 查询或设置波特率，n 为 300 至 115200 的整数。 |
| `getOverrunCount()` | 接收队列空间不足时丢弃的字节数。 |
| `getRxErrorCount()`、`getTxErrorCount()` | 接收超载次数、发送期间遇到接收超载或线路噪声的次数。 |
| `getNoiseCount()` | 收到波特率分频不匹配的数据所影响的游戏刻数。 |

发送队列按两刻容量限制。以 9600 波特率、每字节 10 位、每秒 20 刻计算，每刻线路容量是 48 字节。接收端会同时统计自己发送和接收的流量。多台设备同时连续发送时可能出现帧错误，建议轮流发送。ComputerCraft 读取前的接收缓存容量取 1024 字节和十刻容量中的较大值。

电脑使用的串口地址和波特率保存在连接器的服务端存档中。拆除或卸载后旧外设会失效，重新接入时请重新获取外设。接收缓存、待发数据和错误计数不随 ComputerCraft 外设保存。OC2 外接终端另行保存屏幕及待处理输入输出。

[Forge 世界联调](port-status.md)中使用 ComputerCraft 1.75 通过串口向外接终端发送文本，接收含 0 和 255 的字节数组并核对到达事件及错误计数。

## 实现位置

- [SerialCard](../../src/main/java/li/cil/oc2/serial/SerialCard.java) 提供客机 UART、RPC 方法及 Z80 的 I/O 回调。
- [SerialLine](../../src/main/java/li/cil/oc2/serial/SerialLine.java) 和 [SerialFrame](../../src/main/java/li/cil/oc2/serial/SerialFrame.java) 实现每刻的传输预算和广播帧。
- [SerialPort](../../src/main/java/li/cil/oc2/serial/SerialPort.java) 处理外设队列和线程间交接。[ComputerCraft](../../src/main/java/li/cil/oc2/integration/computercraft/ComputerCraft.java) 通过已安装模组提供的公共外设 API 注册，不打包 ComputerCraft 类。
