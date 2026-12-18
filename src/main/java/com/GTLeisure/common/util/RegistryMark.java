package com.GTLeisure.common.util;

import static net.minecraft.util.StatCollector.translateToLocal;

import java.util.List;

/**
 * Source markers copied from GTLCore: the wording stays exactly 「由GregTech Leisure添加 / Added by GregTech Leisure」
 * and 「由GregTech Leisure修改 / Modified by GregTech Leisure」, and the colour uses the same one-line rainbow codes as
 * GT Modern's {@code TooltipHelper.RAINBOW_SLOW} / {@code RAINBOW}.
 *
 * <p>
 * Unlike the old MessTech implementation this belongs to GTLeisure itself, so the moved items no longer depend on
 * MessTech's tooltip handler being initialised. Callers append {@link #addedLine()} at the end of their own tooltip.
 */
public final class RegistryMark {

    /** 「由GregTech Leisure添加」 - GTLCore's wording, kept as-is. */
    public static final String ADD_KEY = "gtleisure.registry.add";
    /** 「由GregTech Leisure修改」 - GTLCore's wording, kept as-is. */
    public static final String MODIFY_KEY = "gtleisure.registry.modify";

    private RegistryMark() {}

    /** The added marker: GTLCore's text and the slow rainbow code, a fresh colour every tick. */
    public static String addedLine() {
        return TooltipFormattingCode.RAINBOW_SLOW.toString() + translateToLocal(ADD_KEY);
    }

    /** The modified marker: GTLCore's text and the fast rainbow code. Kept for future GTLeisure content. */
    public static String modifiedLine() {
        return TooltipFormattingCode.RAINBOW.toString() + translateToLocal(MODIFY_KEY);
    }

    /** Appends the added marker to a tooltip list, keeping call sites to one line. */
    public static void addAddedLine(List<String> tooltip) {
        if (tooltip != null) tooltip.add(addedLine());
    }
}
