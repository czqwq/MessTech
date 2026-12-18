package com.GTLeisure;

import com.gtnewhorizon.gtnhlib.config.Config.Comment;
import com.gtnewhorizon.gtnhlib.config.Config.DefaultInt;
import com.gtnewhorizon.gtnhlib.config.Config.LangKeyPattern;
import com.gtnewhorizon.gtnhlib.config.Config.Order;
import com.gtnewhorizon.gtnhlib.config.Config.RangeInt;

/**
 * Configuration of the independent GTLeisure mod. The old {@code MessTech.cfg} {@code [wireless]} category is copied
 * into {@code GTLeisure.cfg} by {@link com.GTLeisure.common.migration.LegacyWirelessMigration} when no new value
 * exists.
 */
@com.gtnewhorizon.gtnhlib.config.Config(modid = GTLeisure.MODID, category = "", filename = "GTLeisure")
@LangKeyPattern(pattern = "%mod.config.%cat.%field")
public class Config {

    @Comment("Options of the wireless ME network.")
    @Order(0)
    public static final Wireless wireless = new Wireless();

    public static class Wireless {

        @Comment({
            "Maximum number of wireless ME networks one player may create (-1 = no limit). Reaching the limit does",
            "not stop the player from using networks that were shared with them: it only blocks the create button." })
        @DefaultInt(5)
        @RangeInt(min = -1, max = 1000)
        public int NETWORK_LIMIT_PER_PLAYER = 5;
    }
}
