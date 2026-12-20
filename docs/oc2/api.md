# Forge 1.7.10 第三方外设

在附属模组的公共初始化阶段注册一次，物品注册需覆盖客户端和服务端。依赖的模组 ID 是 `oc2`。提供器 ID 使用小写 `modid:path`，同一类注册表拒绝重复 ID。这里适配了上游的注解式外设和事件接口，现代版的 NeoForge 注册、能力、VM 设备与自定义 Gson 适配器需要另行移植。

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

## 调用与卸载

- 方块设备地址由接口 UUID 和提供器 ID 生成。卡片使用主机 UUID、槽位及提供器 ID。改标签不会改变地址。不同接入面独立检查权限。
- 方块在发现和方法执行时检查已加载区块、原方块与方块实体和 Forge 保护。卡片检查原槽位、物品栈和元数据。即使声明 `synchronize = false`，注册设备的方法也会等到服务器主线程执行。避免阻塞和额外加载区块。
- `@Callback(name = "...", energy = 1)` 可改名并收费，`@Parameter(value = "...", description = "...")` 提供参数说明。可选参数需要实际重载。参数和返回值范围见 [RPC 协议](rpc.md)。MLAPI 短名为 1 至 6 个可打印 ASCII 字符，方法码为 0 至 254，参数及结果各限 256 字节。
- 回调对象可实现 `LifecycleAwareDevice`，在实际挂载时获取资源，用 `DeviceContext` 分别添加和移除两条总线的连接。最后一条连接卸载触发该绑定的 `onDeviceDisposed()`，重启可再次挂载。事件可能从异步线程发出，涉及世界数据的事件由附属模组在服务器线程先调用 `query.canAccess()` 检查权限。
