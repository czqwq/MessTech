package com.MessTech.common.mixin;

/**
 * Mods that can be used as target/exclusion filters for MessTech mixins.
 */
@SuppressWarnings("unused")
public enum TargetMod {

    GREGTECH("GregTech", "gregtech"),
    BLOCK_RENDERER("BlockRenderer6343", "blockrenderer6343"),
    PROGRAMMABLE_HATCHES("Programmable Hatches", "programmablehatches"),
    NOT_ENOUGH_ENERGISTICS("Not Enough Energistics", "neenergistics"),
    ANGELICA("Angelica", "angelica"),
    BLOOD_MAGIC("Blood Magic", "AWWayofTime"),
    ENDER_IO("Ender IO", "EnderIO"),
    THAUMCRAFT("Thaumcraft", "Thaumcraft"),
    /** Applied Energistics 2, the target of the ultra dense channel/controller mixins. */
    APPLIED_ENERGISTICS2("Applied Energistics 2", "appliedenergistics2"),
    GTNH_INTERGALACTIC("GTNH Intergalactic", "gtnhintergalactic"),
    NOT_ENOUGH_ITEMS("Not Enough Items", "NotEnoughItems"),
    SPICE_OF_LIFE("The Spice of Life - Carrot Edition", "SpiceOfLife"),
    YSMU("Yes Steve Model Unofficial", "ysmu");

    private final String modName;
    private final String modId;

    TargetMod(String modName, String modId) {
        this.modName = modName;
        this.modId = modId;
    }

    public String getModId() {
        return modId;
    }

    public String getModName() {
        return modName;
    }
}
