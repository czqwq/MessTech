package com.MessTech.common.potion;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.FoodStats;

import com.MessTech.init.Config;
import com.MessTech.init.MessTech;
import com.gtnewhorizon.gtnhlib.config.ConfigurationManager;

import squeek.applecore.api.AppleCoreAPI;

public final class MTSustenanceEffects {

    // A fractional hit prepays one whole food point. Keep its unused portion across hits and saves.
    private static final String FOOD_CREDIT = "MessTechSatietyCompensationCredit";

    public static Potion satietyCompensation;
    public static Potion nourishment;

    private MTSustenanceEffects() {}

    public static void register() {
        if (satietyCompensation != null) return;

        int compensationId = findId(Config.potions.SATIETY_COMPENSATION_ID, "Satiety Compensation");
        satietyCompensation = new MTSustenancePotion(
            compensationId,
            0xB8783C,
            "potion.messtech.satietyCompensation",
            "satiety_compensation");
        int nourishmentId = findId(Config.potions.NOURISHMENT_ID, "Nourishment");
        nourishment = new MTSustenancePotion(nourishmentId, 0xE64B4B, "potion.messtech.nourishment", "nourishment");

        verifyRegistration();
        Config.potions.SATIETY_COMPENSATION_ID = compensationId;
        Config.potions.NOURISHMENT_ID = nourishmentId;
        ConfigurationManager.save(Config.class);
        MessTech.LOG
            .info("MessTech potion IDs: Satiety Compensation={}, Nourishment={}", compensationId, nourishmentId);
    }

    private static int findId(int requested, String name) {
        if (isAvailable(requested)) return requested;
        if (requested >= 0) {
            MessTech.LOG.warn("{} potion ID {} is occupied or unsupported, selecting a free ID", name, requested);
        }
        // Prefer byte-safe IDs even when EndlessIDs expands the registry. Packs may also enable Hodgepodge's
        // fixPotionLimit, whose PotionEffect constructor truncates IDs above 255.
        for (int id = Math.min(127, Potion.potionTypes.length - 1); id >= 24; id--) {
            if (isAvailable(id)) return id;
        }
        for (int id = 128; id < Potion.potionTypes.length; id++) {
            if (isAvailable(id)) return id;
        }
        throw new IllegalStateException("No free, serializable potion ID for MessTech " + name);
    }

    private static boolean isAvailable(int id) {
        if (id < 1 || id >= Potion.potionTypes.length || Potion.potionTypes[id] != null) return false;
        PotionEffect probe = new PotionEffect(id, 1, 0);
        if (probe.getPotionID() != id) return false;
        NBTTagCompound tag = probe.writeCustomPotionEffectToNBT(new NBTTagCompound());
        if (id > 255) return tag.hasKey("IdExtended", 3) && tag.getInteger("IdExtended") == id;
        // Without an unsigned-byte or extended-ID patch, vanilla cannot reload IDs above 127.
        // Hodgepodge's unsigned-byte patch maps -1 to 255 in the constructor and also fixes the NBT reader.
        return id <= 127 || tag.getInteger("IdExtended") == id || new PotionEffect(-1, 1, 0).getPotionID() == 255;
    }

    public static void verifyRegistration() {
        verifyPotion(satietyCompensation);
        verifyPotion(nourishment);
    }

    private static void verifyPotion(Potion potion) {
        if (Potion.potionTypes[potion.id] != potion) {
            throw new IllegalStateException(
                "A mod overwrote MessTech potion " + potion.getName()
                    + " at ID "
                    + potion.id
                    + ". Choose a free ID in the MessTech potions config.");
        }
        PotionEffect probe = new PotionEffect(potion.id, 200, 0);
        PotionEffect restored = PotionEffect
            .readCustomPotionEffectFromNBT(probe.writeCustomPotionEffectToNBT(new NBTTagCompound()));
        if (restored == null || restored.getPotionID() != potion.id) {
            throw new IllegalStateException(
                "MessTech potion ID " + potion.id + " does not survive saving and loading.");
        }
    }

    public static boolean preservesFood(EntityPlayer player) {
        return nourishment != null && player.isPotionActive(nourishment)
            && player.getHealth() > 0.0F
            && player.getHealth() >= player.getMaxHealth();
    }

    /** Runs after armor, resistance and absorption, before the remaining damage is applied to health. */
    public static float compensateDamage(EntityPlayer player, float damage) {
        if (player.worldObj.isRemote || damage <= 0.0F
            || !Float.isFinite(damage)
            || satietyCompensation == null
            || !player.isPotionActive(satietyCompensation)) return damage;

        FoodStats food = player.getFoodStats();
        NBTTagCompound data = player.getEntityData();
        float credit = data.getFloat(FOOD_CREDIT);
        if (!Float.isFinite(credit) || credit < 0.0F || credit >= 1.0F) credit = 0.0F;
        int availableFood = Math.max(0, food.getFoodLevel());
        float compensated = Math.min(damage, availableFood + credit);
        int spentFood = Math.max(0, (int) Math.ceil(compensated - credit));
        // FoodStats#setFoodLevel is client-only in vanilla 1.7.10. AppleCore supplies the server-safe setter.
        // Intentional easter egg: at full health Nourishment cancels this debit but compensation still applies.
        AppleCoreAPI.mutator.setHunger(player, availableFood - spentFood);
        data.setFloat(FOOD_CREDIT, credit + spentFood - compensated);
        return damage - compensated;
    }

}
