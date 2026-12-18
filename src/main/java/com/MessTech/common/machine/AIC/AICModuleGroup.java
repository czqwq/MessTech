package com.MessTech.common.machine.AIC;

/**
 * AIC 模块组分类，沿用神锻 Godforge 的模块组思路：
 * <ul>
 * <li>神锻在 {@code MTEForgeOfGods#determineCompositionMilestoneLevel()} 里按模块类型统计
 * smelting / molten / plasma / exotic / exotic-magmatter 五类；</li>
 * <li>每个模块机器只属于一个组，控制器可以按组统计模块数量、给不同加成（后续接入 AIC 配方/并行）。</li>
 * </ul>
 * 目前只提供分类与权重，具体模块机器稍后注册时实现 {@link MTEAICModuleBase#getModuleGroup()}。
 */
public enum AICModuleGroup {

    /** 熔炼 / 冶炼 / 合金类模块（对应神锻 Smelting Module）。 */
    SMELTING("machine.aic.module_group.smelting", 1),
    /** 熔融 / 熔融金属类模块（对应神锻 Molten Module）。 */
    MOLTEN("machine.aic.module_group.molten", 2),
    /** 等离子 / 聚变类模块（对应神锻 Plasma Module）。 */
    PLASMA("machine.aic.module_group.plasma", 3),
    /** 奇异物质 / 特殊加工类模块（对应神锻 Exotic Module）。 */
    EXOTIC("machine.aic.module_group.exotic", 4),
    /** 奇异物质的磁物质模式（对应神锻 Exotic Module 的 magmatter 模式，单独计一组）。 */
    EXOTIC_MAGMATTER("machine.aic.module_group.exotic_magmatter", 5),
    ASSEMBLY("machine.aic.module_group.assembly", 1),
    FORMING("machine.aic.module_group.forming", 1),
    CHEMICAL("machine.aic.module_group.chemical", 1),
    SEPARATION("machine.aic.module_group.separation", 1),
    PARTICLE("machine.aic.module_group.particle", 1);

    private final String langKey;
    private final int weight;

    AICModuleGroup(String langKey, int weight) {
        this.langKey = langKey;
        this.weight = weight;
    }

    /** 用于 tooltip / GUI 的本地化键。 */
    public String getLangKey() {
        return langKey;
    }

    /** 分组权重（对应神锻 composition milestone 的 1..5 权重）。 */
    public int getWeight() {
        return weight;
    }
}
