# OC2 虚拟机与低级设备

[机箱与机器人](../../src/main/java/li/cil/oc2/MachineState.java)共用
[VirtualMachine](../../src/main/java/li/cil/oc2/vm/VirtualMachine.java)、
[GuestBoard](../../src/main/java/li/cil/oc2/vm/GuestBoard.java) 和
[VmRunner](../../src/main/java/li/cil/oc2/vm/VmRunner.java)。系统镜像与磁盘格式见[介质说明](media.md)。

## 开机和资源

| 项目 | RISC-V | Z80 |
|---|---|---|
| 处理器 | `cpu_riscv` 或 `cpu_creative` | `cpu_z80` |
| 内存 | 按槽依次映射实际容量，从 `0x80000000` 开始 | CPU 自带 64 KiB，已覆盖整个地址空间 |
| 引导 | 复位跳板转入 RAM 开头，设备树放进能容纳它且不与固件重叠的内存区 | `0x0000–0x1FFF` 映射 8 KiB 只读 ROM，写入被忽略。清除 `BOOTRM` 端口的位 0 后才能访问该区间的 RAM |
| 设备 | MMIO、VirtIO、9P、RPC、MLAPI | 独立 I/O 端口、设备枚举器、MLAPI |
| 计数 | 已退休指令数 | T 状态数 |

CPU 的物品 NBT 中，`oc2` 子标签下的整数 `frequency` 决定频率。最低 20 Hz，普通 CPU 的上限分别取
`riscvCycleBudgetPerSecond` 和 `z80CycleBudgetPerSecond`，创造处理器上限为 1 GHz。
内存条按 [Content.capacity](../../src/main/java/li/cil/oc2/Content.java) 读取字节数，包括
`oc2Capacity` 和 `oc2.capacity`。例如半速 RISC-V 配 12 MiB 内存时，将频率设为服务器 RISC-V
预算的一半，将内存容量设为 `12582912`。改动硬件后需要重新上电。

[MountContext](../../src/main/java/li/cil/oc2/vm/MountContext.java) 在分配 RAM 前向所有机器共享的
`maxAllocatedMemory` 额度预留字节，在配置文件中由 `vm.memoryLimitMiB` 控制。
固件缓冲区、终端和调用同一接口的设备也计入。开机失败或卸载时，
先移除设备并释放直接内存，再归还本次预留。该额度约束受管分配，不能统计 JVM 或其他模组的全部开销。

每台机器最多排队或执行一个 CPU 时间片。每个服务器 tick 用频率除以 20 得到周期数，整数余数留给后续
tick。线程繁忙、终端输出积压或到达时间片上限都会使实际进度降低。背包、方块、能量和总线扫描在服务器
线程处理。存档、拆卸和停服时先等待运行中的时间片退出，仍然排在队列中的任务可以直接撤销。

## 保存和恢复

世界 NBT 记录虚拟机是否有待启动、错误信息和快照引用。CPU、内置设备、终端缓冲区和 RAM 经
[SnapshotStore](../../src/main/java/li/cil/oc2/storage/SnapshotStore.java) 写入独立文件。恢复前比较机器
UUID、架构、频率、硬件顺序、映射地址、IRQ 和介质身份。只向本次挂载的对象恢复字段，不按存档里的
类名实例化对象。

- RISC-V 的运行固件在 RAM 中，移除外接启动闪存后可从快照继续执行。
- 第 2 版快照额外保留 Z80 原始 ROM。换入其他闪存后，即使客体切回 ROM，也能读到原来的代码。
  第 1 版 Z80 快照没有这些字节，恢复时仍需提供原来的固件。
- 移除整个驱动器或更换映射设备会改变硬件身份。仅更换驱动器里的介质由存储侧处理。
- 操作系统发出的重启请求走冷启动。卸载区块时先保存再释放资源，区块回来后尝试恢复。失败时保留仍可
  识别的旧引用，删除暂停快照前会检查所有者和文件完整性。
- 启动挂载时若世界存储文件数达到 `maxBlobCount`，虚拟机会释放本次已申请的内存和介质，保留原快照，
  在总线正常的情况下等待 200 tick 后重新挂载。剩余等待时间随世界保存，手动关机会取消重试。
  单盘超过 `maxBlobCapacity` 同样显示存储已满，但与介质不一致、内存或供电不足一样，需要修复后手动启动。
- 拆机前在服务器线程调用 `prepareRemoval()`，等待 CPU 的当前时间片完成并写回已挂载介质。
  这一步不会额外写入 RAM 快照。写盘失败时保留虚拟机和未提交的数据，调用方应中止拆机以便再次尝试。

## 编写低级设备

通过[物品或方块设备提供者](api.md)返回
[VMDevice](../../src/main/java/li/cil/oc2/api/bus/device/vm/VMDevice.java) 实例。它也可实现 RPC 或
MLAPI 接口。纯 MMIO 或端口设备需要客体驱动，不能依赖 Lua 自动识别。需要自行写入启动代码时实现
[FirmwareLoader](../../src/main/java/li/cil/oc2/api/bus/device/vm/FirmwareLoader.java)。

1. 在服务器线程的 `mount(VMContext)` 中申请内存额度、设备地址和 IRQ，再注册 Guava
   `@Subscribe` 监听器。只允许在本次挂载期间申请资源。常规设备用 `getDeviceRangeAllocator()`，
   物理内存用 `getMemoryRangeAllocator()`。Z80 自动分配端口前要在 Sedna 的
   `DevicePortRegistry` 中登记端口宽度。
2. RISC-V 物品设备自动分配从 `0x20000000 + 槽号 × 0x1000` 开始，外部设备从
   `0x30000000` 开始。Z80 的 `0xFF` 端口保留。使用已分配的 IRQ 位掩码操作中断控制器。
   需要固定地址或 IRQ 时把值随设备状态保存，下次挂载时显式申请原值。
3. 返回 `VMDeviceLoadResult.success()` 表示挂载完成。临时失败用 `fail()`，总线正常时延迟
   200 tick 重试。永久失败用 `fail().asPermanent()`。同一个 Java 设备实例不能同时挂到两台虚拟机。
   失败时仅已成功挂载的设备收到 `unmount()`，失败设备负责收回自己的临时资源。
4. `VMInitializingEvent` 在第一次执行指令前由 CPU 工作线程发出。固件加载器使用事件的
   `memory()` 和 `programStartAddress()` 写入程序。该内存句柄仅在回调期间有效。启动失败可抛出
   `VMInitializationException`。已执行过初始化的快照恢复时跳过这一步。
5. `VMResumedRunningEvent` 在首次运行或解除暂停时由工作线程发出。`VMPausingEvent` 在服务器
   线程等待当前时间片退出后发出。监听器应在返回前暂停异步修改。普通连续时间片之间不会反复发送
   暂停和恢复事件。服务器线程需要从外部修改设备时先调用 `getRuntime().join()`。
6. 保存自定义寄存器使用 `Device.serializeNBT()` 和 `deserializeNBT()`。卸载时停止后台工作，
   释放资源并丢弃旧上下文。地址和 IRQ 会自动撤销。挂载期间更换物理设备需重新上电。

可运行的双架构固件示例和挂载失败用例见
[VMDeviceTest](../../src/test/java/li/cil/oc2/vm/VMDeviceTest.java)。旧版快照、ROM、配额和设备树
边界见 [VirtualMachineTest](../../src/test/java/li/cil/oc2/vm/VirtualMachineTest.java)。
[GuestBootTest](../../src/test/java/li/cil/oc2/vm/GuestBootTest.java) 使用实际客体介质和模拟宿主。
这些检查不覆盖 Forge 世界加载、联机包同步或其他模组提供者的实际运行。
