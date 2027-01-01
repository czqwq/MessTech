# Blood Magic 陨星仪式 · 混乱物质齿轮

启动陨星仪式后，把 **1 个混乱物质齿轮**（`gearGtChaosMatter`）丢到主仪式石上方。召唤消耗 **2,147,483,647 LP**。在 NEI 中对齿轮按 **U** 可以翻看全部产物，对矿石按 **R** 可以反查对应页。6 页展示的是同一颗陨星的全部产物。

## 半径与期望产量

在 GT5U 5.09.54.265 和 Blood Magic 1.9.16 的开发服中，[配方](../src/main/java/com/MessTech/common/recipe/MTBloodMagicRecipes.java) 共收录 **338 种矿石**，权重均为 1。下表按无试剂、完整球体内每格都能放置方块计算。

| 项目 | 数值 |
| --- | ---: |
| 基础半径 / 直径 | 114 格 / 229 格 |
| 矿石总量 | 6,289,117 个（100%） |
| 填充方块数量 | 0 个（0%） |
| 每种矿石的生成概率 | 1/338（约 0.29586%） |
| 每种矿石的期望数量 | 约 18,607 个 |

[球体计算](../src/main/java/com/MessTech/common/recipe/MTMeteorSize.java) 沿用 Blood Magic 的判定 `x² + y² + z² < (半径 + 0.5)²`，按方块坐标逐列计数。每格从全部矿种中等概率抽取，每种矿石的期望数量为 `球体格数 ÷ 矿种数`。NEI 显示四舍五入后的期望数量。即使用了增加填充率的试剂，填充概率也保持为 0。

> 这是整活配方。原生撞击会引发大范围爆炸，并尝试放置数百万个方块。每格独立随机选取产物，且只能在空气处放置。地形、世界高度和试剂都会影响实际产量。

## 试剂

Blood Magic 1.9.16 的 `NEIMeteorRecipeHandler.addMeteorReagentInfo` 在填充率为 0 时隐藏填充效果。`RitualEffectSummonMeteor.performEffect` 仍会在成功召唤时从主仪式石扣除每种储量足够的试剂各 1,000 单位。按开发服 `config/BloodMagic/meteors/reagents/` 下的配置，这条配方有以下效果。

| 试剂 | 实际效果 |
| --- | --- |
| `terrae` | 半径增加 1 格，变为 115 格 |
| `orbisTerrae` | 半径增加 2 格，变为 116 格 |
| `crystallos`、`incendium`、`tenebrae` | 只能替换填充方块，在此配方上消耗后无效果 |

两种增加半径的试剂同时使用时，`MeteorReagentRegistry.getLargestRadiusIncrease` 只取最大的加成。要召唤最大的纯矿陨星，单用 `orbisTerrae` 即可。

## 全部矿种

加载时读取 GregTech、BartWorks 和 GT++ 已注册的矿石，不按 NEI 可见性或自然生成条件筛选，隐藏矿种也会进入配方。每种材料选取一种有效的普通矿石方块，岩层变体和贫瘠矿石不重复计权。整合包的矿石注册表变化时，配方随之更新。

下表按材料内部名排序，对应[齿轮用途的 NEI 分页](../src/main/java/com/MessTech/common/mixin/late/MixinNEIMeteorRecipeHandler.java)。每页从左到右读，前五页各 63 种，末页 23 种。中文材料名沿用 GTNH 汉化。第 2 页的 `Flerovium_GT5U` 在汉化中使用专用字形，这里用元素符号 Fl 标识。

### 第 1 页（1–63）

| 材料 | 内部名 | 材料 | 内部名 | 材料 | 内部名 |
| --- | --- | --- | --- | --- | --- |
| 精金 | `Adamantium` | 钇砷铜矿（Cd） | `AgarditeCd` | 钇砷铜矿（La） | `AgarditeLa` |
| 钇砷铜矿（Nd） | `AgarditeNd` | 钇砷铜矿（Y） | `AgarditeY` | 硫碲金锗矿 | `Alburnite` |
| 神秘蓝金 | `Alduorite` | 铁铝榴石 | `Almandine` | 铝 | `Aluminium` |
| 氟化铝 | `Aluminiumfluoride` | 明矾石 | `Alunite` | 琥珀 | `Amber` |
| 镅 | `Americium` | 紫水晶 | `Amethyst` | 氨 | `Ammonia` |
| 古花岗岩 | `AncientGranite` | 钙铁榴石 | `Andradite` | 锑 | `Antimony` |
| 磷灰石 | `Apatite` | 阿迪特 | `Ardite` | 砷 | `Arsenic` |
| 砷黄铁 | `Arsenopyrite` | 石棉 | `Asbestos` | 砷汞钯 | `Atheneite` |
| BArTiMaEuSNeK | `BArTiMaEuSNeK` | 带状铁矿 | `BandedIron` | 重晶石 | `Barite` |
| 重晶石（Ra） | `BariteRa` | 钡 | `Barium` | 玄武岩矿砂 | `BasalticMineralSand` |
| 氟碳镧铈矿 | `Bastnasite` | 铝土矿 | `Bauxite` | 基岩 | `Bedrockium` |
| 膨润土 | `Bentonite` | 铍 | `Beryllium` | 铋 | `Bismuth` |
| 辉铋 | `Bismuthinite` | 泡铋 | `Bismutite` | 黑钚 | `BlackPlutonium` |
| 蓝黄玉 | `BlueTopaz` | 硼砂 | `Borax` | 斑铜 | `Bornite` |
| 棕褐铁矿 | `BrownLimonite` | 镉 | `Cadmium` | 铯 | `Caesium` |
| 方解石 | `Calcite` | 二硅化钙 | `CalciumDisilicide` | 氢化钙 | `CalciumHydride` |
| 木卫四冰 | `CallistoIce` | 碳 | `Carbon` | 二氧化碳 | `CarbonDioxide` |
| 锡石 | `Cassiterite` | 锡石矿砂 | `CassiteriteSand` | 铈硅石 | `Cerite` |
| 铈 | `Cerium` | 赛特斯石英 | `CertusQuartz` | 暗影秘银 | `Ceruclase` |
| 黄铜矿 | `Chalcopyrite` | 充能赛特斯石英 | `ChargedCertusQuartz` | 奶酪 | `Cheese` |
| 铬 | `Chrome` | 铬铁矿 | `Chromite` | 铬铝电气石 | `Chromo-Alumino-Povondraite` |

### 第 2 页（64–126）

| 材料 | 内部名 | 材料 | 内部名 | 材料 | 内部名 |
| --- | --- | --- | --- | --- | --- |
| 白石棉 | `Chrysotile` | 朱砂 | `Cinnabar` | 煤 | `Coal` |
| 钴 | `Cobalt` | 辉钴矿 | `Cobaltite` | 溴汞石 | `Comancheite` |
| 硫铂矿 | `Cooperite` | 铜 | `Copper` | 宇宙中子态素 | `CosmicNeutronium` |
| 赤铅矿 | `Crocoite` | 粗制铑金属 | `CrudeRhodiumMetal` | 冰晶石 | `Cryolite` |
| 冰晶石（F） | `CryoliteF` | 玄铁 | `DarkIron` | 深渊铁 | `DeepIron` |
| 溴硫铋矿（Br） | `DemicheleiteBr` | 戴斯 | `Desh` | 钻石 | `Diamond` |
| 硅藻土 | `Diatomite` | 双锂 | `Dilithium` | 久辉铜 | `Djurleite` |
| 白云石 | `Dolomite` | 龙 | `Draconium` | 觉醒龙 | `DraconiumAwakened` |
| 硬铝 | `Duralumin` | 镝 | `Dysprosium` | 蓝石 | `Electrotine` |
| 琥珀金 | `Electrum` | 通流琥珀金 | `ElectrumFlux` | 绿宝石 | `Emerald` |
| 金刚砂 | `Emery` | 氧化富集硅岩混合物 | `Enriched-NaquadahOxideMixture` | 铒 | `Erbium` |
| 铕 | `Europium` | 铁橄榄石 | `Fayalite` | 钨铁 | `Ferberite` |
| 火石 | `Firestone` | Fl（114 号元素） | `Flerovium_GT5U` | 磷铝铈矿 | `Florencite` |
| 氟铁电气石 | `Fluor-Buergerite` | 氟碳铈矿 | `Fluorcaphite` | 氟石（F） | `FluoriteF` |
| 氟石 | `Fluorspar` | 尖晶石 | `FoolsRuby` | 力量 | `Force` |
| 力之宝石 | `Forcicium` | 力场宝石 | `Forcillium` | 镁橄榄石 | `Forsterite` |
| 漂白土 | `FullersEarth` | 硅铍钇矿（Ce） | `GadoliniteCe` | 硅铍钇矿（Y） | `GadoliniteY` |
| 钆 | `Gadolinium` | 方铅矿 | `Galena` | 镓 | `Gallium` |
| 红石榴石 | `GarnetRed` | 石榴石矿砂 | `GarnetSand` | 黄石榴石 | `GarnetYellow` |
| 硅镁镍矿 | `Garnierite` | 镁钛矿 | `Geikielite` | 海绿石 | `Glauconite` |
| 海绿石矿砂 | `GlauconiteSand` | 金 | `Gold` | 花岗岩矿砂 | `GraniticMineralSand` |

### 第 3 页（127–189）

| 材料 | 内部名 | 材料 | 内部名 | 材料 | 内部名 |
| --- | --- | --- | --- | --- | --- |
| 石墨 | `Graphite` | 绿铬云母 | `GreenFuchsite` | 绿色蓝宝石 | `GreenSapphire` |
| 硫镉 | `Greenockite` | 钙铝榴石 | `Grossular` | 石膏 | `Gypsum` |
| 钙铁辉石 | `Hedenbergite` | 终末 | `HeeEndium` | 黑铝钙石 | `Hibonite` |
| 钬 | `Holmium` | 碲化金铊 | `Honeaite` | 钨酸锰 | `Huebnerite` |
| 氢 | `Hydrogen` | 灵宝 | `Ichorium` | 钛铁矿 | `Ilmenite` |
| 铟 | `Indium` | 无尽催化剂 | `InfinityCatalyst` | 风之魔晶 | `InfusedAir` |
| 地之魔晶 | `InfusedEarth` | 混沌魔晶 | `InfusedEntropy` | 火之魔晶 | `InfusedFire` |
| 注魔金 | `InfusedGold` | 秩序魔晶 | `InfusedOrder` | 水之魔晶 | `InfusedWater` |
| 硫砷铱 | `Irarsite` | 铱 | `Iridium` | 铱金属渣 | `IridiumMetalResidue` |
| 铁 | `Iron` | 玉 | `Jade` | 碧玉 | `Jasper` |
| 高岭石 | `Kaolinite` | 硫铑铱矿 | `Kashinite` | 妖金 | `Koboldite` |
| 蓝晶石 | `Kyanite` | 铊盐 | `Lafossaite` | 镧石（Ce） | `LanthaniteCe` |
| 镧石（La） | `LanthaniteLa` | 镧石（Nd） | `LanthaniteNd` | 镧 | `Lanthanum` |
| 青金石 | `Lapis` | 碘钙石 | `Lautarite` | 蓝金石 | `Lazurite` |
| 浸出渣 | `LeachResidue` | 铅 | `Lead` | 深铅 | `Ledox` |
| 莱普生石 | `Lepersonnite` | 锂云母 | `Lepidolite` | 褐煤 | `Lignite` |
| 锂 | `Lithium` | 斜方砷铁 | `Loellingite` | 镥 | `Lutetium` |
| 菱镁矿 | `Magnesite` | 镁 | `Magnesium` | 磁铁矿 | `Magnetite` |
| 孔雀石 | `Malachite` | 锰 | `Manganese` | 玛玉灵 | `Manyullyn` |
| 陨铁 | `MeteoricIron` | 甲烷 | `Methane` | 云母 | `Mica` |
| 钯碲硒矿 | `Miessiite` | 芒硝 | `Mirabilite` | 秘银 | `Mithril` |

### 第 4 页（190–252）

| 材料 | 内部名 | 材料 | 内部名 | 材料 | 内部名 |
| --- | --- | --- | --- | --- | --- |
| 辉钼矿 | `Molybdenite` | 钼 | `Molybdenum` | 独居石 | `Monazite` |
| 神秘水晶 | `MysteriousCrystal` | 深空秘银 | `Mytryl` | 硅岩 | `Naquadah` |
| 富集硅岩 | `NaquadahEnriched` | 氧化硅岩混合物 | `NaquadahOxideMixture` | 超能硅岩 | `Naquadria` |
| 氧化超能硅岩混合物 | `NaquadriaOxideMixture` | 钕 | `Neodymium` | 下界石英 | `NetherQuartz` |
| 下界之星 | `NetherStar` | 中子 | `Neutronium` | 镍铬矿 | `Nichromite` |
| 镍 | `Nickel` | 铌 | `Niobium` | 钾硝石 | `Niter` |
| 氮 | `Nitrogen` | 油砂 | `Oilsands` | 铝电气石 | `Olenite` |
| 橄榄石 | `Olivine` | 蛋白石 | `Opal` | 橙钒铅铜 | `OrangeDescloizite` |
| 山铜 | `Orichalcum` | 奥利哈钢 | `Oriharukon` | 合成玉 | `Orundum` |
| 锇 | `Osmium` | 氧 | `Oxygen` | 钯 | `Palladium` |
| 钯金属 | `PalladiumMetallicPowder` | 镍黄铁矿 | `Pentlandite` | 珍珠岩 | `Perlite` |
| 溴硫银汞 | `Perroudite` | 磷酸盐 | `Phosphate` | 生铁 | `PigIron` |
| 沥青铀矿 | `Pitchblende` | 铂 | `Platinum` | 铂金属 | `PlatinumMetallicPowder` |
| 钚-239 | `Plutonium` | 钚-241 | `Plutonium241` | 铯榴石 | `Pollucite` |
| 锗铀钇矿 | `Polycrase` | 钼钙矿 | `Powellite` | 镨 | `Praseodymium` |
| 堇云石 | `Prasiolite` | 钷 | `Promethium` | 浮岩 | `Pumice` |
| 黄铁矿 | `Pyrite` | 烧绿石 | `Pyrochlore` | 软锰矿 | `Pyrolusite` |
| 镁铝榴石 | `Pyrope` | 量子 | `Quantium` | 石英矿砂 | `QuartzSand` |
| 石英岩 | `Quartzite` | 放射性矿物混合物 | `RadioactiveMineralMix` | 稀土（I） | `RareEarthI` |
| 稀土（II） | `RareEarthII` | 稀土（III） | `RareEarthIII` | 稀有金属渣 | `RarestMetalResidue` |
| 雄黄 | `Realgar` | 红钒铅锌 | `RedDescloizite` | 红铬云母 | `RedFuchsite` |

### 第 5 页（253–315）

| 材料 | 内部名 | 材料 | 内部名 | 材料 | 内部名 |
| --- | --- | --- | --- | --- | --- |
| 红锆石 | `RedZircon` | 红石 | `Redstone` | 焙烧铁 | `RoastedIron` |
| 焙烧镍 | `RoastedNickel` | 岩盐 | `RockSalt` | 硫铟铜 | `Roquesite` |
| 铷 | `Rubidium` | 褐铜 | `Rubracium` | 红宝石 | `Ruby` |
| 虚恩 | `Runite` | 金红石 | `Rutile` | 盐 | `Salt` |
| 硝石 | `Saltpeter` | 钐 | `Samarium` | 铌钇矿（Y） | `SamarskiteY` |
| 铌钇矿（Yb） | `SamarskiteYb` | 蓝宝石 | `Sapphire` | 钪 | `Scandium` |
| 白钨矿 | `Scheelite` | 暗影金属 | `Shadow` | 暗影铁 | `ShadowIron` |
| 生硅 | `Silicon` | 太阳能级硅（多晶硅） | `SiliconSolarGrade` | 银 | `Silver` |
| 皂石 | `Soapstone` | 方钠石 | `Sodalite` | 锰铝榴石 | `Spessartine` |
| 闪锌矿 | `Sphalerite` | 锂辉石 | `Spodumene` | 辉锑矿 | `Stibnite` |
| 锶 | `Strontium` | 硫 | `Sulfur` | 二氧化硫 | `SulfurDioxide` |
| 滑石 | `Talc` | 钽铁矿 | `Tantalite` | 钽 | `Tantalum` |
| 坦桑石 | `Tanzanite` | 熔火之石 | `Tartarite` | 碲 | `Tellurium` |
| 碲汞钯 | `Temagamite` | 生镃 | `TengamRaw` | 铽 | `Terbium` |
| 黄氯汞 | `Terlinguaite` | 黝铜矿 | `Tetrahedrite` | 方钍石 | `Thorianite` |
| 钍 | `Thorium` | 铥 | `Thulium` | 泰伯利亚 | `Tiberium` |
| 锡 | `Tin` | 榍石 | `Titanite` | 钛 | `Titanium` |
| 黄玉 | `Topaz` | 磷酸三钙 | `TricalciumPhosphate` | 三元金属 | `Trinium` |
| 三钛 | `Tritanium` | 天然碱 | `Trona` | 钨酸锂 | `Tungstate` |
| 钨 | `Tungsten` | 晶质铀矿 | `Uraninite` | 铀-238 | `Uranium` |
| 铀-235 | `Uranium235` | 钙铬榴石 | `Uvarovite` | 钒镁电气石 | `Vanadio-Oxy-Dravite` |

### 第 6 页（316–338）

| 材料 | 内部名 | 材料 | 内部名 | 材料 | 内部名 |
| --- | --- | --- | --- | --- | --- |
| 钒 | `Vanadium` | 钒磁铁矿 | `VanadiumMagnetite` | 蛭石 | `Vermiculite` |
| 温特姆 | `Vinteum` | 胶木 | `Vulcanite` | 幽冥剧毒结晶 | `Vyroxeres` |
| 硫铋铜 | `Wittichenite` | 硅灰石 | `Wollastonite` | 钼铅矿 | `Wulfenite` |
| 磷钇矿 | `Xenotime` | 黄褐铁矿 | `YellowLimonite` | 镱 | `Ytterbium` |
| 钇矿 | `Yttriaite` | 硅钍钇矿 | `Yttrialite` | 钇 | `Yttrium` |
| 铈钇矿 | `Yttrocerite` | 沸石 | `Zeolite` | 钛铌铅钠石 | `Zimbabweite` |
| 锌 | `Zinc` | 锆石 | `Zircon` | 钛锆酸钙 | `Zirconolite` |
| 锆星叶石 | `Zircophyllite` | 钛锆钍矿 | `Zirkelite` |  |  |
