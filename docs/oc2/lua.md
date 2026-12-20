# OC2 的 OC1 Lua 兼容环境

在 OpenOS II 终端输入 `oc1` 进入交互环境，或用 `oc1 /home/demo.lua arg1 arg2` 执行脚本。脚本可通过 `...` 获取参数。普通 `lua` 也能加载 `component`、`sides`、`colors`、`bit32` 和 `serialization`。依赖 OC1 版 `event`、`thread`、`robot`、`shell`、`term`、`filesystem`、`io` 或 `os` 的程序应使用 `oc1`。

```lua
local component = require("component")
local sides = require("sides")
for address, kind in component.list() do print(address, kind) end
if component.isAvailable("redstone") then
  print(component.redstone.getInput(sides.west))
end
if component.isAvailable("transposer") then
  local t = component.transposer
  print(t.getInventorySize(sides.up))
end
```

连接 OC 原生网络后，可通过 `component.list`、`component.proxy` 和 `component.invoke` 使用桥接器公布的组件，包括 Computronics 的 `tape_drive`。用 `require("event").pull(5, "modem_message")` 等待消息。附加的 `component.batch(address, calls)` 可批量调用，每个调用用 `{method = "方法名", args = table.pack(...)}` 表示。失败时已完成的调用不会回滚。`component.dispose(value)` 可主动释放桥接的 OC 用户数据。

原生 OC 文件系统可在兼容环境中手动挂载。将示例中的地址替换为 `component.list("filesystem", true)` 列出的目标磁盘地址。挂载后可用 `loadfile`、`dofile` 和 `require` 加载其中的脚本。

```lua
local fs = require("filesystem")
assert(fs.mount(assert(fs.proxy("磁盘地址")), "/mnt/oc"))
package.path = "/mnt/oc/lib/?.lua;" .. package.path
dofile("/mnt/oc/demo.lua")
assert(fs.umount("/mnt/oc"))
```

## 兼容范围

- 解释器为 OpenOS II 的 Lua 5.4。兼容层提供常用 Lua 5.2 函数和 OpenOS 用户空间 API。旧版字节码、原生 OC 启动内核、磁盘镜像、完整 devfs 与多用户权限管理不在支持范围内。桥接器过滤 internet 和 debug 组件。
- OC2 转运器和机器人库存控制器优先按物理槽位访问。OC1 脚本的槽位与储罐查询从 1 开始，`transferFluid` 的可选源储罐参数沿用 OC1 的从 0 开始计数规则。较旧设备会退回侧面可见槽位。机器人操作取决于已安装的模块，内部储罐只有一个。
- 虚拟 GPU 使用 80×24 终端，回读范围限于兼容 GPU 管理的内容。串口输入模拟按键释放。线程由客体协作调度，长循环应定期调用 `event.pull` 或 `os.sleep`。子进程共享客体运行环境，复杂管道和重定向由 OpenOS II shell 处理。

## 验证范围

2 MiB 的 Sedna 客体启动 OpenOS II 后运行了 OC1 原版 `ps`、`source`、`cp`、`mv`、`tree`、`redstone` 和 Computronics 原版 `tape.lua`。磁带与红石使用模拟 Java 设备和实际 RPC 通道，覆盖含零字节的数据、中文标签和多面信号。尚未在 Minecraft 世界中验证真实附属模组及设备交互。
