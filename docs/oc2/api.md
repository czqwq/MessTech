# Forge 1.7.10 第三方外设

在附属模组的公共初始化阶段注册一次，物品注册需覆盖客户端和服务端。依赖的模组 ID 是 `oc2`。提供器 ID 使用小写 `modid:path`，同一类注册表拒绝重复 ID。上游附属模组需用这里的 Forge 1.7.10 查询对象和 `API` 注册，替换现代 NeoForge 注册表、能力、世界和物品类型后重新编译。

如果你拥有方块或方块实体的源码，可以直接在公共实例方法上标注 OC2 的 `@Callback` 或 `@IOCallback`。总线会按接入面自动发现这两类对象，分别使用保留的提供器 ID `oc2:block` 和 `oc2:block_entity`。自动发现仅收录这些 OC2 注解。OC1 的 `li.cil.oc.api.machine.Callback`、Computronics 与其他 OC1 驱动走[原生 OC 联动](opencomputers.md)。若方法需要位置、接入面或主机相关状态，应使用下面的显式提供器，避免在共享的 Block 单例上存储每个坐标的数据。

## 给原版熔炉加一个只读设备

```java
import java.util.Optional;
import net.minecraft.tileentity.TileEntityFurnace;
import li.cil.oc2.api.API;
import li.cil.oc2.api.bus.device.io.IOOutputStream;
import li.cil.oc2.api.bus.device.object.*;

public final class FurnaceProbe {
    public static void register() {
        API.registerBlockDeviceProvider("example:furnace_probe", query -> {
            if (!(query.getBlockEntity() instanceof TileEntityFurnace)) return Optional.empty();
            return Optional.of(new ObjectDevice(new Probe((TileEntityFurnace) query.getBlockEntity())));
        });
    }

    @RPCDeviceDescription(typeName = "furnace_probe")
    @IODeviceDescription(name = "HEAT")
    public static final class Probe {
        private final TileEntityFurnace furnace;
        public Probe(TileEntityFurnace furnace) { this.furnace = furnace; }

        @Callback(description = "Remaining burn time in ticks.")
        public int burnTime() { return furnace.furnaceBurnTime; }

        @IOCallback(0)
        public void read(IOOutputStream out) throws java.io.IOException {
            out.writeU16(burnTime());
        }
    }
}
```

调用 `FurnaceProbe.register()`，用总线接口连接熔炉后，在装有 OC2 脚本的 RISC-V 客体里运行下列 Lua 代码。MLAPI 客体可查找 `HEAT`，调用方法码 0，按小端无符号 16 位读取结果。

```lua
local probe = assert(require("devices"):find("furnace_probe"))
print(probe:burnTime())
```

## 卡和模块

`API.registerItemDeviceProvider("example:dice", diceItem, query -> Optional.of(new ObjectDevice(new DiceDevice())))` 为指定物品的全部元数据注册电脑卡。重载 `registerItemDeviceProvider(id, item, metadata, robot, provider)` 可限定元数据，`robot = true` 用于机器人模块。服务端查询可读取架构、容器和卡槽。修改卡片自身 NBT 后调用 `query.markDirty()`。提供器的 `getEnergyConsumption` 返回运行期间每 tick 额外耗能。

提供设备的物品还会把物品注册名作为该槽位各接口的别名，保留原设备地址、类型和 MLAPI 短名。内置卡片、机器人模块、第三方卡及通用物品能力都使用这一规则。Lua 可用 `require("devices"):find("oc2:scanner_module")` 查找扫描模块，C 可用 `mlapi_find(0, "REDSTN", "oc2:redstone_interface_card")` 区分红石卡和红石接口方块。MLAPI 的六字符限制只针对主短名，别名可以更长，仍须是可打印 ASCII。

### 存档和便携状态

实现 `ItemDevice` 时，可分别保存两类状态。

- `exportToItemStack(tag)` 写入允许随物品移动、可能发给客户端的数据。主机会在换卡、打包和保存时调用，按提供器 ID 隔离在物品的 `oc2:providers` 下。每次传入空标签，保留空标签会删除该提供器的旧数据。超过 Forge 物品包大小限制的更新会被跳过并记录警告。重新挂载前由 `importFromItemStack(tag)` 读取。
- `Device.serializeNBT()` 的私有状态保存在主机世界数据 `OC2ExternalDevices` 中。恢复同一主机后，匹配地址、槽位、物品和元数据、架构的设备先导入便携数据，再调用 `deserializeNBT(tag)`。拆机和单独移动卡片只带走便携数据。同一位置换入另一张相同型号的卡也会重新创建设备。

### 编程式接口

需要动态方法或已有协议实现时，可以直接实现下列接口。返回的设备用于卡片时还要实现 `ItemDevice`。

- `RPCDevice.getMethodGroups()` 提供 `RPCMethodGroup` 或 `RPCMethod`。固定签名可继承 `AbstractRPCMethod`，参数用 `RPCParameter` 描述。动态分派在 `findOverload(invocation)` 选择方法，选择阶段应避免副作用。没有静态重载表的组会在客体显示为可变参数。可用 `Callbacks.collectMethods(object)` 复用注解回调。
- `IODevice.getIOName()` 和 `getIOMethods()` 提供短名及方法码。每个 `IOMethod.invoke(invocation)` 使用 `getInput()` 和 `getOutput()` 的字节流。可用 `IOCallbacks.collectMethods(object)` 收集注解方法。两个接口的 `invocation.consumeEnergy(amount)` 仅允许在同步方法执行期间调用。
- `VMDevice` 可在启动时映射设备并申请中断，详见[虚拟机接口](vm.md)。同一个对象可以同时实现多个接口。方法表和短名在绑定时读取，运行中变化的能力可在方法实现中动态分派。

例如，下面的只读方法接收整型参数并返回它的两倍。

```java
RPCMethod twice = new AbstractRPCMethod("double", int.class, () -> int.class) {
    @Override
    protected Object invoke(Object... arguments) {
        return (Integer) arguments[0] * 2;
    }
};
```

## 调用与卸载

- 方块设备地址由接口 UUID 和提供器 ID 生成。卡片使用主机 UUID、槽位及提供器 ID。改标签不会改变地址。不同接入面独立检查权限。
- 方块在发现和方法执行时检查已加载区块、原方块与方块实体和 Forge 保护。卡片检查原槽位、物品栈和元数据。即使声明 `synchronize = false`，注册设备的方法也会等到服务器主线程执行。避免阻塞和额外加载区块。
- `@Callback(name = "...", energy = 1)` 可改名并收费，`@Parameter(value = "...", description = "...")` 提供参数说明。可选参数需要实际重载。参数和返回值范围见 [RPC 协议](rpc.md)。MLAPI 短名为 1 至 6 个可打印 ASCII 字符，方法码为 0 至 254，参数及结果各限 256 字节。
- 回调对象可实现 `LifecycleAwareDevice`，在实际挂载时获取资源，用 `DeviceContext` 分别添加和移除两条总线的连接。无关线缆或标签变化保留原设备。关机、挂起和启动重试可以多次挂载和卸载同一对象。移除设备或卸载主机后，最后一个接口卸载才触发 `dispose()`，`ObjectDevice` 会转发为 `onDeviceDisposed()`。事件可能从异步线程发出，涉及世界数据的事件由附属模组在服务器线程先调用 `query.canAccess()` 检查权限。
