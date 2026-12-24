/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.List;

import net.minecraft.item.ItemStack;

import li.cil.oc2.Content;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcDevice;

/** Physical robot modules are one device per slot. The network tunnel mounts on the VM directly. */
public final class RobotModules {

    private RobotModules() {}

    public static void addDevices(RobotEntity robot, List<RpcDevice> out) {
        for (int slot = 8; slot < robot.hardware()
            .getSizeInventory(); slot++) {
            ItemStack stack = robot.hardware()
                .getStackInSlot(slot);
            if (stack == null) continue;
            String name = Content.id(stack);
            RobotModule module = switch (name) {
                case "block_operations_module" -> new BlockOperationsModule(robot, slot);
                case "crafting_module" -> new CraftingModule(robot, slot);
                case "inventory_operations_module" -> new InventoryOperationsModule(robot, slot);
                case "scanner_module" -> new ScannerModule(robot, slot);
                case "tank_operations_module" -> new TankOperationsModule(robot, slot);
                default -> null;
            };
            if (module != null) {
                String type = name.substring(0, name.length() - "_module".length());
                out.add(RpcDevice.forItem(robot.machineId() + ":module:" + slot + ":" + type, type, module, stack));
            }
        }
    }
}
