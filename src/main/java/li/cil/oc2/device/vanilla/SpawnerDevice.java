/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;
import java.util.Locale;

import net.minecraft.entity.EntityList;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.MobSpawnerBaseLogic;
import net.minecraft.tileentity.TileEntityMobSpawner;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "SPAWNR")
public final class SpawnerDevice extends VanillaDevice<TileEntityMobSpawner> {

    SpawnerDevice(MachineHost host, TileEntityMobSpawner spawner, ForgeDirection side) {
        super(host, spawner, side);
    }

    @RpcMethod
    public String getEntityType() {
        MobSpawnerBaseLogic logic = tile().func_145881_a();
        String name = logic.getEntityNameToSpawn();
        if (name == null || !EntityList.stringToClassMapping.containsKey(name)) return null;
        MobSpawnerBaseLogic.WeightedRandomMinecart data = logic.getRandomEntity();
        return entityName(name, data == null ? null : data.field_98222_b);
    }

    @RpcMethod(description = "The original 1.7.10 entity name used by OC1's mob_spawner.")
    public String getSpawningMobName() {
        return tile().func_145881_a()
            .getEntityNameToSpawn();
    }

    @IOCallback(1)
    public void getEntityType(IOOutputStream out) throws IOException {
        writeText(out, getEntityType());
    }

    // EntityList still uses pre-flattening save names. Preserve unknown mod entities' exact registry keys.
    static String entityName(String name, NBTTagCompound data) {
        int variant = data == null ? 0 : switch (name) {
            case "Skeleton" -> data.getByte("SkeletonType");
            case "Zombie" -> data.getBoolean("IsVillager") ? 1 : 0;
            case "EntityHorse" -> data.getInteger("Type");
            case "Ozelot" -> data.getInteger("CatType");
            default -> 0;
        };
        return entityName(name, variant);
    }

    /** The scanner can read these variants directly from the live entity without serializing it. */
    public static String entityName(String name, int variant) {
        String path = switch (name) {
            case "Skeleton" -> variant == 1 ? "wither_skeleton" : "skeleton";
            case "Zombie" -> variant == 1 ? "zombie_villager" : "zombie";
            case "EntityHorse" -> switch (variant) {
                    case 1 -> "donkey";
                    case 2 -> "mule";
                    case 3 -> "zombie_horse";
                    case 4 -> "skeleton_horse";
                    default -> "horse";
                };
            case "CaveSpider" -> "cave_spider";
            case "PigZombie" -> "zombified_piglin";
            case "LavaSlime" -> "magma_cube";
            case "EnderDragon" -> "ender_dragon";
            case "WitherBoss" -> "wither";
            case "MushroomCow" -> "mooshroom";
            case "SnowMan" -> "snow_golem";
            case "Ozelot" -> variant >= 1 && variant <= 3 ? "cat" : "ocelot";
            case "VillagerGolem" -> "iron_golem";
            case "XPOrb" -> "experience_orb";
            case "LeashKnot" -> "leash_knot";
            case "SmallFireball" -> "small_fireball";
            case "ThrownEnderpearl" -> "ender_pearl";
            case "EyeOfEnderSignal" -> "eye_of_ender";
            case "ThrownPotion" -> "potion";
            case "ThrownExpBottle" -> "experience_bottle";
            case "ItemFrame" -> "item_frame";
            case "WitherSkull" -> "wither_skull";
            case "PrimedTnt" -> "tnt";
            case "FallingSand" -> "falling_block";
            case "FireworksRocketEntity" -> "firework_rocket";
            case "Boat" -> "boat";
            case "MinecartRideable" -> "minecart";
            case "MinecartChest" -> "chest_minecart";
            case "MinecartFurnace" -> "furnace_minecart";
            case "MinecartTNT" -> "tnt_minecart";
            case "MinecartHopper" -> "hopper_minecart";
            case "MinecartSpawner" -> "spawner_minecart";
            case "MinecartCommandBlock" -> "command_block_minecart";
            case "EnderCrystal" -> "end_crystal";
            case "Item", "Painting", "Arrow", "Snowball", "Fireball", "Creeper", "Spider", "Giant", "Slime", "Ghast", "Enderman", "Silverfish", "Blaze", "Bat", "Witch", "Pig", "Sheep", "Cow", "Chicken", "Squid", "Wolf", "Villager" -> name
                .toLowerCase(Locale.ROOT);
            default -> null;
        };
        return path == null ? name : "minecraft:" + path;
    }
}
