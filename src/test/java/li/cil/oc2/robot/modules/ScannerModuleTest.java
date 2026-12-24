/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import static org.junit.Assert.assertEquals;

import net.minecraft.entity.item.EntityEnderCrystal;
import net.minecraft.entity.monster.EntitySkeleton;
import net.minecraft.entity.monster.EntityZombie;

import org.junit.Test;

public class ScannerModuleTest {

    @Test
    public void scannerReadsTheLiveEntityTypeAndVariant() {
        assertEquals("minecraft:end_crystal", ScannerModule.name(new EntityEnderCrystal(null)));
        EntitySkeleton skeleton = new EntitySkeleton(null);
        assertEquals("minecraft:skeleton", ScannerModule.name(skeleton));
        skeleton.setSkeletonType(1);
        assertEquals("minecraft:wither_skeleton", ScannerModule.name(skeleton));
        EntityZombie zombie = new EntityZombie(null);
        assertEquals("minecraft:zombie", ScannerModule.name(zombie));
        zombie.setVillager(true);
        assertEquals("minecraft:zombie_villager", ScannerModule.name(zombie));
    }

    @Test
    public void inspectAndScanUseModernVanillaIds() {
        assertEquals("minecraft:end_crystal", ScannerModule.entityName("EnderCrystal", 0));
        assertEquals("minecraft:cave_spider", ScannerModule.entityName("CaveSpider", 0));
        assertEquals("minecraft:iron_golem", ScannerModule.entityName("VillagerGolem", 0));
        assertEquals("minecraft:zombified_piglin", ScannerModule.entityName("PigZombie", 0));
        assertEquals("minecraft:experience_orb", ScannerModule.entityName("XPOrb", 0));
        assertEquals("minecraft:chest_minecart", ScannerModule.entityName("MinecartChest", 0));
        assertEquals("minecraft:pig", ScannerModule.entityName("Pig", 0));
    }

    @Test
    public void variantsUseTheSameIdsAsSpawners() {
        assertEquals("minecraft:skeleton", ScannerModule.entityName("Skeleton", 0));
        assertEquals("minecraft:wither_skeleton", ScannerModule.entityName("Skeleton", 1));
        assertEquals("minecraft:zombie", ScannerModule.entityName("Zombie", 0));
        assertEquals("minecraft:zombie_villager", ScannerModule.entityName("Zombie", 1));
        assertEquals("minecraft:donkey", ScannerModule.entityName("EntityHorse", 1));
        assertEquals("minecraft:mule", ScannerModule.entityName("EntityHorse", 2));
        assertEquals("minecraft:zombie_horse", ScannerModule.entityName("EntityHorse", 3));
        assertEquals("minecraft:skeleton_horse", ScannerModule.entityName("EntityHorse", 4));
        assertEquals("minecraft:ocelot", ScannerModule.entityName("Ozelot", 0));
        assertEquals("minecraft:cat", ScannerModule.entityName("Ozelot", 2));
    }

    @Test
    public void scannerPreservesModNamespacesAndUnrecognizedRegistryKeys() {
        assertEquals("other:EnderCrystal", ScannerModule.entityName("other:EnderCrystal", 0));
        assertEquals("other:Some.Mob", ScannerModule.entityName("other.Some.Mob", 0));
        assertEquals("my.mod:Some.Mob", ScannerModule.entityName("my.mod:Some.Mob", 0));
        assertEquals("ThirdPartyMob", ScannerModule.entityName("ThirdPartyMob", 0));
    }
}
