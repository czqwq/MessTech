# MessTech Knowledge Dump

**Context-preservation knowledge base** (work continues after context loss). Own-code notes `repo-readme.md`, GT5U
notes `GT5U-NOTES.md`.

---

## Project layout

- Mod package `com.MessTech`.
- Machines: `com.MessTech.common.machine.loaders.MTMachineLoader.loadMachines()` in `CommonProxy.postInit()`;
  blocks: `com.MessTech.common.block.MTBlocks.registerBlocks()`, first.
- Item list enum: `com.MessTech.common.item.MTItemList` (GT ItemList pattern).
- Machine IDs: MTDTPF = 32400, MTComputingCenter = 32401, MTHatchRack = 32402, MTAssFactory = 32403.
- Lang: `src/main/resources/assets/messtech/lang/{en_US,zh_CN}.lang`.

## Machine base hierarchy

```
MTMultiMachineBase<T>
├── MTMultiThreadMachineBase<T>
│   └── MTNanoScaleFoundry
├── MTGeneratorMultiBase<T>
├── MTModuleMultiMachineBase<T>
├── MTWirelessMultiMachineBase<T>
│   └── ParallelismAcrossMultiMachineBase<T>
└── CalculateMultiMachineBase<T>
    └── MTComputingCenter
```

### MTMultiMachineBase
- Base on GT `MTEExtendedPowerMultiBlockBase`: `ProcessingLogic` setup, mode switching, Waila NBT/body; no wireless
  code (-> `MTWirelessMultiMachineBase`).
- `getEnergyHatchTier()`: highest `MTEHatch#getInputTier()` over `getExoticAndNormalEnergyHatchList()` (exotic
  laser/multi-amp + mixed-tier plain hatches); every "energy hatch tier" gate reads it, not GT's
  `getInputVoltageTier()` (only `mEnergyHatches`, 0 there).

### MTModuleMultiMachineBase (module system)
- Files: `common/machine/Base` - `MTModuleMultiMachineBase<T>`, `IMTModule`, `MTModuleType`, `MTModuleValues`,
  `MTModuleHatchElement`; `common/machine/hatch` - `MTModuleHatchBase` (plain `MTEHatch`, no inventory, one decal
  per module), `MTModuleSpeedHatch`, `MTModuleEuHatch`, `MTModuleParallelHatch` + `MTModuleParallelHatchGui`;
  `common/gui/base/MTModuleMultiMachineBaseGui`.
- Decal `getOverlayPath()`: icon under `textures/blocks` (`ModuleHatch/OVERLAY_PowerController`,
  `..._SpeedController`, `..._ParallelController`), resolved once per class in `registerIcons`, over the front-face
  casing, active/inactive (like `MTReactorAccessHatch`/`MTReactorHeatHatch`); needs GT's
  `BlockMachines#registerBlockIcons` (`registerIcons` *before* `sGTBlockIconload`, so a
  `Textures.BlockIcons.custom` container survives). 40-frame `.mcmeta` (`frametime` 2, 4 s loop) -> animated.
- Module = whatever the machine links into its module slot (a hatch); it reports, the machine aggregates.
- `MTModuleType`: `EU_DISCOUNT`, `SPEED_BONUS`, `PARALLEL_CONTROL` (= `MTModuleType.defaultSupported()`), plus
  opt-in `CROSS_RECIPE_PARALLEL`, `WIRELESS` (`getSupportedModuleTypes()`).
- Types are a **set** (composite module needs no own type); `acceptsModule()` needs every type supported + tier in
  range. Tier = GT tier index: `IMTModule.MIN_TIER` = 5 (IV) .. `MAX_TIER` = 14 (MAX), `isValidTier()` else.
- Folding: EU/speed **multiply** into `getBaseEuModifier()` / `getBaseSpeedBonus()`; parallel **supplies** -
  `getMaxParallelRecipes()` = `getModuleParallel()` (highest `IMTModule#getParallel`), else
  `getBaseMaxParallelRecipes()`; the number **is** the parallel (`baseParallel = module.getParallel()`), 64 at IV
  stay 64. One only (`addModule`), like TST's `checkSingleModularHatch` (= second controller a structure error).
  `isModuleParallelAdditive()` opts into `base + module` instead (the LPF is the only user).
  Three methods **final**, `getBase*` hooks (defaults 1 / 1 / 1).
- `checkMachine` final: `clearModules()` + `checkMachineStructure(...)`; rebuilt each check, so a pulled hatch loses
  its bonus (TST: `resetModularHatchCollections()`).
- Linking: `addModuleHatchToMachineList(te, casingIndex)` behind `MTModuleHatchElement.Module`
  (`IHatchElement<MTModuleMultiMachineBase<?>>`); opt in with
  `buildHatchAdder(MyMachine.class).casingIndex(casing).hint(1).atLeast(MTModuleHatchElement.Module).build()`.
  `IMTModule#onLinkedToMachine(casingIndex)` passes the casing texture, so the base never names hatch types. Unused.
- Values (`MTModuleValues`, IV..MAX):
  - speed: `{0.95,0.85,0.75,0.70,0.65,0.40,0.35,0.20,0.10,0.01}` = 5% faster at IV up to 100x at MAX;
    `getSpeedBonus()` **is** the entry = fraction of duration left (no TST `SpeedMultiplierOfSpeedController` ×2).
  - EU: TST `PowerConsumptionMultiplierOfPowerConsumptionController` `{0.95,0.9,0.85,0.8,0.75,0.7,0.5,0.25}`, tail
    halved -> `{...,0.125,0.0625}` = 5% saved at IV up to 93.75% at MAX.
  - parallel: `1 << (2 * (tier - 2))` = 64 at IV up to 16,777,216 at MAX, GUI-lowerable (1..ceiling,
    `setParallelFromGui`, NBT `parallel`).
  - TST controllers ZPM..MAX (T1..T8), ours IV..MAX: T1 = IV, only UXV/MAX EU entries extrapolated (speed ours).
- Items: `MT_ID + 40..49` speed, `+50..59` EU, `+60..69` parallel (one per tier IV..MAX), looped from
  `MTItemList.SPEED_MODULES` / `EU_MODULES` / `PARALLEL_MODULES` in `MTMachineLoader`; lang `machine.module.*` both
  files (`speed.name`, `speed.desc.0`, `eu.name`, `eu.desc.0`, `parallel.name`, `parallel.desc.0/1`,
  `parallel.label`, `desc.install`).
- Tooltip factor, decimal: speed `MTModuleValues#speedBonusText` = `0.95` .. `0.01`, two decimals (hides float
  noise: `0.95F` is `0.949999988079071`); EU `MTModuleValues#euModifierText` = `0.95` .. `0.0625`, four decimals, no
  trailing zeros (the last two entries need them), percent `euDiscountText` = 5% .. 93.75% kept for the harness;
  parallel = ceiling + "configurable in the GUI" (the `1..ceiling` range is the GUI field's); all close with
  `desc.install` = 可用于模块化机器 / usable in a modular machine. **No author line**:
  `MTMachineLoader#brandAsModuleProject` -> animated `Add by: ModularProject` brand
  (`AuthorDynamic.MODULE_PROJECT` / `MTModuleProjectText`, Huge Chemical Reactor look), not the
  `AuthorDynamic#registerOn` pair.
- Recipes (`GTRecipes#addModuleRecipes`): 30 **assembler**, one per family per tier = TST's `ModularHatchesRecipes`
  crossed with GTNL's parallel controller hatch: 4 `TIER_HULLS[tier]`, flat 16 of that tier's components, 16
  circuits (`TIER_CIRCUIT_MATERIALS[tier]`), 16 plates of `MODULE_MATERIALS[i]`, plus `144 * 16` L of that material
  as melt - flat counts on purpose, the tier is paid for in *which* material and which `TIER_RECIPE_EU[tier]`.
  Duration `MINUTES * (i + 1)` (1 minute at IV, 10 at MAX). Components per family (TST's split): speed 3x field
  generator + motor + piston, parallel field generator + robot arm + conveyor, EU 2x field generator + emitter;
  circuits 4 / 5 / 6 mark them in NEI, like the `4` GTNL puts on its controller hatch.
  - `TIER_HULLS` GT-tier indexed, two names GT's own: `Hull_MAX` = **UHV** hull (MAX was the top tier then), MAX
    uses `Hull_MAXV`; TST's `Hull_ZPM, Hull_UV, Hull_MAX, Hull_UEV, ...` agrees.
  - `MODULE_MATERIALS` by module index: tungstensteel, enderium, naquadah alloy, neutronium (GT5U's muffler hatches
    for those tiers), then TST's cosmic neutronium, infinity, transcendent metal, space time, MHDCSM, magmatter.
- Waila (`MTModuleMultiMachineBase#getWailaBody`, `machine.module.waila.*` both languages): three module lines last,
  tooltip order - 耗时减免 / Duration reduction, 耗电减免 / EU discount, 并行 / Parallel; values = tooltip ones
  (`MTModuleValues#speedBonusText` / `#euModifierText`, parallel via `NumberFormatUtil#formatNumber`), colours in
  the lang text (`§7` label, `§b` / `§a` / `§e` values), a line only while linked; flags/numbers via
  `getWailaNBTData` (server-side only, no structure scan on a client).
- Parallel GUI field (`common/gui/base/MTModuleMultiMachineBaseGui`, `getGui()`): linked parallel module's label +
  text field beside the machine data; `getParallelForGui()` / `getParallelCeilingForGui()` in, `setParallelForGui()`
  -> `IMTModule#setParallelFromGui` out (new interface defaults + `IMTModule#getMaxParallel`), `IntSyncValue`s
  (`allowC2S`, only the server knows the module). Hatch keeps its own MUI2 GUI (`MTModuleParallelHatchGui`),
  `useMui2()` overridden there: `MTEHatch#useMui2()` is `false` by default (GT's MUI1 GUI), while
  `MTEMultiBlockBase#useMui2()` (any machine) is MUI2.
- Optional types only *reported*: `hasModule(type)`, `getModules(type)`, `getModuleCycleNum()` (highest
  `IMTModule#getCycleNum`), `hasWirelessModule()`; real loops need the wireless (`MTWirelessMultiMachineBase`) or
  cross recipe (`MTMultiThreadMachineBase` / `ParallelismAcrossMultiMachineBase`) base - Java cannot
  bridge both chains, so modules *and* wireless needs a composition registry helper. None yet.
- References: TST `ModularizedMachineBase` / `ModularizedMachineSupportAllModuleBase` (modules as hatches,
  static/dynamic controllers into machine accumulators, `MultiExecutionCoreMachineBase` = cross recipe core);
  EU/parallel from TST + the ceiling formula, speed ours.
- Harness `tools/modulebase/verify_module_base.py`: 97 source checks + `ModuleBaseHarness` (102 runtime,
  `tools/modulebase/stubs`); EU table vs TST's `Config.java`, parallel vs `1 << (2 * (tier - 2))`, tier names vs
  `GTValues.VN`; mutation-tested (EU tail, additive parallel, single-parallel rule, `clearModules()`,
  `isOptional()`). Its speed checks (`SPEED_MULTIPLIER`, TST ×2 law, `speedMultiplier`) still encode the old table,
  stale; request-only.
- Next: wire `MTModuleHatchElement.Module` into a real structure, add the composite module (one hatch, two types;
  the API allows it), fix the numbers of the optional cross recipe and wireless modules.

### MTWirelessMultiMachineBase
- State: `ownerUUID`, `EnableWirelessFunc`, `EnableWireless`, `wirelessParallel`, `isRecipeProcessing`, `costingEU`,
  `costingEUText`, `cycleNum`.
- `isWirelessModeAvailable()`, `isWirelessModeEnabled()`, `isEnableWireless()`, `setEnableWireless(boolean)`,
  `setWirelessParallel(int)`, `getWirelessParallel()`, `startRecipeProcessing()` / `endRecipeProcessing()`,
  `initWirelessNetwork()`, `onFirstTick()`, `onPreTick()`.
- Power path: `checkWirelessPower(eut,duration,maxParallel)` (simulate before consume),
  `validateWirelessPowerForRecipe(eut,duration,maxParallel)` (shared validation), `startWirelessRecipe(...)` (power
  first, then inputs), `wirelessModeProcessOnce()` (one cycle), `checkProcessingWirelessLoop()` (opt-in multi-cycle).
- Hooks: `prepareProcessing()`, `getExtraEUCostMultiplier()`, `getWirelessModeProcessingTime()`,
  `getDefaultWirelessMode()`, `setupWirelessProcessingPowerLogic()`; Waila writes `wirelessMode` + `costingEUText`
  (`无线模式` / `耗电`), NBT saves `enableWireless`, `wirelessParallel`.

### MTGeneratorMultiBase
- Extends `MTMultiMachineBase` (not the wireless-consumption base); keeps `lEUt` positive, `checkProcessing()`
  returns `GENERATING` on a generic ProcessingLogic success with `lEUt > 0`.
- Wireless EU output supported, defaults **off**: state `ownerUUID`, `EnableWirelessFunc` (available, default true),
  `EnableWireless`; `setEnableWireless(true)` needs wireless available and no dynamo/exotic-dynamo hatches;
  `onRunningTick()` in wireless mode feeds `getCurrentGenerationEUt()` to the owner's network, not dynamo hatches;
  `addToMachineList()` also takes dynamo, exotic dynamo (multi-Amp) and laser-output hatches, and
  `addEnergyOutputMultipleDynamos()` fills both dynamo lists.
- Waila: wired mode = GT's generation line; wireless writes `wirelessMode` + `generatedEUText`, shows `无线模式` /
  `无线发电` (same comma + scientific formatting as `MTWirelessMultiMachineBase`) plus current-process `总发电量`
  (compact `(n MAX)` suffix above MAX-tier voltage; `n = floor(total / 2147483640)`), computed as
  `wirelessGenerationPerTick * mMaxProgresstime` (BigInteger) = whole process output, not a running total. NBT:
  `enableWireless`.
- Parallelism: default `getMaxParallelRecipes()` = `Integer.MAX_VALUE` (subclasses may lower);
  `getParallelForAvailable(availableAmount, requiredAmount)` caps by the GT power-panel parallel override and the
  available fuel/input amount. Helpers: `getCurrentGenerationEUt()`, `startGenerating(...)`, `setEnergyUsage()`,
  `getParallelForAvailable(...)`.

### MTMultiThreadMachineBase
- Tick-driven worker base, paired with `common/gui/base/MTMultiThreadMachineGui`; the persistent task list remains
  `nsfTasks`. `MTNanoScaleFoundry` is its concrete machine. The controller's short GT cycle schedules workers;
  `onRunningTick` supplies EU and auxiliary resources before advancing individual tasks by one tick.
- `startRecipeProcessing` records tasks that were already settled. `endRecipeProcessing` waits for the superclass
  and its programmable-hatch mixin hooks, then retains newly created tasks and runs `afterInputSettlement` actions
  only if all hatch results succeeded and no stop was requested during that window. Failure removes only new tasks;
  previously paid worker tasks survive stopped, including tasks waiting for output. Ordinary stops outside input
  settlement preserve workers too. This is a controller-state safeguard, not an inventory rollback.
- Workers protect outputs. The default implementation checks capacity for the full batch. Nano-Scale Foundry
  overrides `canOutputTask` and `finishTask` to commit partial deliveries. A blocked worker waits without using EU.
  EU/t totals saturate at `Long.MAX_VALUE` rather than wrapping negative. Equal-priority workers rotate their first
  scheduling position each controller cycle, preventing an always-busy early pool from monopolizing new-start power.

### ParallelismAcrossMultiMachineBase
- Extends `MTWirelessMultiMachineBase`; wireless `checkProcessing()` calls `checkProcessingWirelessLoop()`, each
  cycle may pick a different recipe, outputs accumulate.
- `setWirelessCycleNum(int)` sets `cycleNum`; validation inherited (`getUserEU` + `addEUToGlobalEnergyMap`).

### MTParallelHelper / one batch calculation (`Config.machines.ENABLE_ONE_BATCH_CALCULATOR`)
- `MTProcessingLogic` uses `MTParallelHelper` for the Chemical Twister, DTPF, AIC base modules, Assembly Factory,
  LPF, DBB Furnace, BosesCraftingArray and Nano-Scale Foundry mode 1. Generators and space modules have separate
  processing paths. The helper uses GT's protected state, including the double EU modifier and custom callbacks.
- `MTRecipeInputs` uses GT's merged item matcher (ore dictionary, catalysts, special NBT-sensitive items) and
  Forge fluid equality including tags. Alternative fluids use the selected substitute's own amount. Overlapping
  inputs reserve disjoint amounts with narrower matches first. Complex alternatives can yield a conservative count.
  Chance inputs require full stock and roll once for the combined run. The server checks every reserved stack
  before applying the planned deductions. Failed startup leaves the inputs and any new recipe lock uncommitted.
- Existing GT locks retain ingredient choices. The locked path skips GT's int stock precheck and never calls
  `SingleRecipeCheck.checkRecipeInputs(true, ...)`. Stock sums and per-ingredient costs use long arithmetic.
  A new lock records a full single run, independent of chance rolls. If a single ingredient in one recipe
  exceeds the GT lock format's int range, creation fails before consumption.
- `MTParallelPower` measures fractional duration before rounding the total throughput down. With 100 lanes and
  0.75 tick per operation the limit is 133. Normal batch mode adds at most 128 ticks of total work per run.
  For first parallel F, total N and baseline duration D, the bill uses T = ceil(D × N / F) ticks and
  ceil(first EU/t × D × N / (F × T)) EU/t. Integer EU/t rounding can add less than T EU to the run.
- `Config.machines.ENABLE_ONE_BATCH_CALCULATOR` (default **false**, 启用单批计算器) combines available inputs
  into one run when the recipe has consumable inputs. It ignores performance and concurrent power caps, checks
  single-recipe power, and retains the output, duration and machine-specific hard limits. It uses the actual
  parallel count for OC, then divides EU/t by that count (rounding up) and multiplies ticks by it. DTPF wireless
  keeps its selector and balance limit in every mode. AIC fixed cycles disable both forms of batch extension.
- `MTParallelOutputs` builds one slot list for output protection and production. It respects machine output
  limits and chance multipliers, skips empty entries, and simulates worst-case quantities with GT ejection
  transactions. The maximum combined amount per run is 65,536 × Integer.MAX_VALUE across all output types
  to bound the number of split result stacks. Parallel is reduced before allocating stacks.
- For perfect overclocks (equal time and power factors), `MTProcessingLogic#recipePower` caps the final 1-tick
  draw at the rounded-up energy of the work performed, including EU, speed and heat modifiers. For example, one
  Chemical Twister circuit 16 peroxide recipe (1,966,080 EU/t × 32 ticks, no heat discount) costs 62,914,560 EU
  even if three 4× overclocks would take just 0.5 tick. `MTParallelHelper` calls `OverclockCalculator#setCurrentParallel`
  to record filled sub-tick parallels before extra batch-mode work extends the duration. Ordinary overclocks keep
  their normal power increase. The cap precedes the one-batch division and `onRecipeStart` so wireless prepayment
  sees the final EU/t.

### CalculateMultiMachineBase / MTComputingCenter
- `CalculateMultiMachineBase<T>` extends `MTMultiMachineBase<T>`; adds uncertainty, data input/output, racks
  (`MTHatchRack`), holders and wireless computation output hatch lists.
- Modes: 0 = Nano Computing, 1 = Research Station, 2 = Scanner; research/scanner share the computation/packet-loss
  logic. Heat: `machineHeat` MAX 10,000,000, cryotheum active cooling, passive when stopped, overheat melts rack
  components and locks racks (also the mode switch). Waila values reset while inactive (manual shutdown too).

## Machines

### 巨型植物栽培、生物演化与电路装配

三台主机的结构与模式、培育费用、EEC 掉落和压印存储见[使用与数值说明](mega-machines/README.md)及[离线结构预览](mega-machines/preview.html)。

### 工业蒸汽多方块

20 款双等级加工机、供汽仓、四档超频及配方见 [设计说明](steam/design.md) 和 [离线预览](steam/preview.html)。五档锅炉、输出仓、上下行仓、命令和蒸汽能源护目镜见[进阶锅炉与无线蒸汽网络](steam/boilers-and-network.md)。原有需求与验收步骤见[蒸汽系列实现清单](steam/TODO.md)。

### MTDTPF
- Extends `MTWirelessMultiMachineBase`; wireless needs an AAF in the controller slot + tier >= 5 (`detecttier()`),
  then no-overclock, 0.75 EU/duration modifier, wireless parallel selector.
- Runtime ramp: `running_time` 3600s to full efficiency; decay when idle.
- After tier and voltage checks, the selector and wireless balance set a hard limit. Once the final power,
  duration, output space and inputs are valid, `commitInputs` calls `startWirelessRecipe` to prepay and apply
  the input plan. If inputs changed, the payment is refunded. A successful prepayment sets hatch usage to zero.

### MTNQDAFReactor
- Extends `MTGeneratorMultiBase` (generator + optional wireless output); Naquadah-fuel reactor casings/coils, no
  energy input, dynamo or wireless.
- Work efficiency: 100% at start, +1% per 30 s running, max 400%; a fuel batch burns
  `baseDuration * efficiency / 100` ticks; idle decay DTPF/Plasma Forge style, floor 100%.
- Fluids (from Large Naquadah Reactor): Liquid Air 1,000,000 L/s while running; coolant
  IC2/Super Coolant/Cryotheum/Tachyon -> 105/150/275/500% output; excited liquids
  Caesium/U-235/Naquadah/Atomic Separation Catalyst/Space -> 2/3/4/16/64x output and fuel usage.
- Coil tier I-IV gives 1x-4x EU/t output multiplier.
- Auto parallel = fuel amount / per-batch fuel requirement (capped by the GT power-panel parallel override); each
  parallel multiplies fuel consumption, EU/t and byproducts.
- Spacetime: molten spacetime freezes efficiency decay 30 s; cost doubles per dose, from 1 L/s (one drain per dose)
  to max 1,073,741,824 L/s; does **not** pause efficiency growth.
- No dynamo hatch in `checkMachine` -> auto enables wireless output (`MTGeneratorMultiBase`).

### MTReactor (nuclear reactor)
- `MTMachineLoader` registers the [vertical twin-loop reactor](reactor/preview.html) as `MTItemList.MTReactor`
  (32499, `MTVerticalReactor`). Its 25×15×15 shape has 1,813 occupied positions including the controller.
  The preview maps to `MTReactor.STRUCTURE` at layer `14 - y`, row `7 - z`, column `12 + x` before `transpose`.
  The controller offset is (12, 12, 0). Both layouts accept 114 C positions (input, access, coolant input),
  24 K positions (heat control, buses, hot coolant output) and 9 J positions (dynamos).
- `MTReactorLegacy` keeps the original 32415 ID, `MTReactor` internal name, 33×9×9 shape and (3, 4, 1) offset.
  Existing builds still work. Both classes use the same reactor logic and NBT. Each selects its own cached
  definition and offsets for construction and validation. Only the legacy tooltip calls `addStructureDeprecatedLine()`.
  `GTRecipes.addReactorRecipes()` makes the new controller in the EV assembler. Crafting the old controller alone
  converts it into one new controller. Conversion is one-way and requires rebuilding the structure.
- Generation (`MTReactor#getEuPerOutput()`): `EU/t = core output × 5 × IC2's balance/energy/generator/nuclear × 2`;
  `× 2` = `MESSTECH_OUTPUT_MULTIPLIER`, a maintainer balance decision, not config - named on purpose, not a defect
  (`docs/GT5U-NOTES.md` §15). GTNH `config/IC2.ini` `nuclear = 5.0` -> 1 output point = 25 EU/t as in IC2
  (`TileEntityNuclearReactorElectric#getOfferedEnergy()`, GT5U's NEI nuclear fake recipe); quad uranium rod
  12 pulses × `sEnergy` 2 = 24 output -> 600 EU/t, 1200 here.
- **Heat per page, anchored on the access hatch block**: `Map<ChunkCoordinates, int[]>` keyed by the owning
  `MTReactorAccessHatch` (`MTReactorHeatSystem.PageOwner#mtReactorKey()`); the old global-order `int[]` renumbered on
  add/remove/move (block-coordinate sort) -> heat migrated silently. `retainOnly()` drops a departed hatch's heat +
  countdown.
- **Cycle in `onPostTick()`, not `checkProcessing()`** (the base skips that while off): cycle, cooling and countdown
  run; only fuel/energy are gated, via `isAllowedToWork()` -> `couldRun()` -> `mLastCouldRun`
  (`ReactorContext#produceEnergy()`, tested by IC2's fuel rods) -> off reactor burns nothing, heat still moves.
- **Countdown, not explosion**: a page at/over its ceiling arms `MTReactorHeatSystem.MELTDOWN_COUNTDOWN_TICKS = 600`
  (30 s); `armCountdowns()` per material cycle keeps the original deadline (ceiling pinning cannot postpone it),
  `clearCountdown()` a page back under, `resetCountdown()` all (player action: heat hatch change, fluid toggle);
  `explodeExpiredCountdowns()` per `onPostTick()` on an absolute tick. Persisted as remaining ticks
  (`mtReactorArmedCountdowns`), re-anchored on load (`setLoadClock()` -> `refreshCountdownClock()`), ticking only
  while loaded.
- **Ceiling change rescales heat, no detonation** (`onCapacityChanged()`): × `new ceiling / old ceiling` (90% stays
  90%); the old `heat / maxHeat` check detonated next cycle on a UHV -> EV heat hatch swap.
- **Plating counts again (IC2 style)**: live `ReactorContext#setMaxHeat()` -> `MTReactorHeatSystem.setPageMaxHeat()`;
  plating lifts *its own* 9x6 page's ceiling over the heat control hatch value, largest bonus per page wins
  (layout-independent); `getPageMaxHeat()` = ceiling, `MAX_HEAT_BONUS_PER_ITEM` per item, `MAX_HEAT_CAPACITY` for the
  sum; `resetPageBonus()` per page pass -> a removed plating stops at once. Before: no-op, so plating was heat effect
  modifier + bigger explosion only.
- **Passive cooling** = heat control hatch tier (`docs/GT5U-NOTES.md` §15): `MTReactorHeatSystem.tick()` removes
  `rate / 20` HU per tick, fractionally accumulated (no rate rounded away), from pages holding >= 5% of the hottest
  page's heat (empty pages must not eat the budget), halved during a countdown; runs while off too.
- **World heat effects once per cycle, not per page**: `applyHeatEffects()` on the hottest page's ratio + heat effect
  modifier (no N-fold irradiation/ignition); meltdown still per page.
- **`STABILITY_PREDICTION_CYCLES = 20`**: `predictFuture(boolean)` repeats the heat pass on page copies until
  equilibrium or the ceiling -> GUI/Waila `getCyclesToMeltdown()` (`-1` = stable), not a "next cycle fatal" boolean.
  The **first** simulated cycle is the only part the machine's logic reads (`mNextCycleDoomed` -> the locked-component
  soft stop); the extrapolation above it is display-only, so `refreshPrediction()` throttles it:
  `STABILITY_REFIT_CYCLES = 5` between re-measures (the cached countdown is decremented once per producing cycle in
  between), `STABILITY_URGENT_CYCLES = 3` re-measures every cycle near the alarm, a layout change
  (`computeShapeSignature()`, which ignores wear on purpose) re-measures at once, and a non-producing reactor -
  IC2 rods return before the heat pass while `produceEnergy()` is false - refreshes only every
  `IDLE_PREDICTION_REFRESH_CYCLES = 20` cycles. In the profile that prompted this (a soft-stopped reactor, i.e. exactly
  the non-producing case) the projection was 1.33% of the server tick against 0.01% for the real material cycle - 83%
  of the machine's own cost - because it re-simulated up to 20 heat passes per page per second for a display number.
- **Per-tick work is cached, not re-swept**: `refreshHatches()` only rebuilds the coordinate-sorted hatch list when
  `mHatchesDirty` (structure re-check / a dead hatch) instead of allocating a list, a composed `Comparator` and
  `MTReactorHeatSystem.retainOnly()`'s `HashMap` every tick; `refreshSlotScan()` answers
  `hasMissingLockedComponents()` / `hasLowOrDoomedLockedComponents()` / `getReactorComponentCount()` from one sweep
  per game tick (`mSlotScanTick`, invalidated by a rebuilt hatch list and by `processAutoMatchTarget()`); the locked
  slot auto in/out pass runs once per material cycle (`AUTO_MATCH_INTERVAL_TICKS`) and every tick only while a reactor
  soft stop waits for a fix; `MTReactorAccessHatch.mtReactorKey()` caches its `ChunkCoordinates`, which the heat store
  uses as a map key inside the component loops.
- **Rated EU/t is GT5U output**: `getRatedEUPerTick()` = last cycle's accumulation, shown as the GUI/Waila "rated
  output / generation" line. The EU leaves through the shared generator path (`lEUt > 0` ->
  `MTEExtendedPowerMultiBlockBase#onRunningTick()` -> `addEnergyOutput()`); whatever the dynamo hatches cannot take
  is lost silently (the shared base caps the injection instead of exploding), so there is no reactor-side
  shortfall tracking.
- **Fluid ("wet") mode** (`onScrewdriverRightClick`, per controller): coolant input + hot coolant output hatch, else
  soft-stop; 1 mB `ic2coolant` per 1 HU component heat (`MTReactorHeatSystem.coolantForHeat()`,
  `COOLANT_PER_BUFFER_UNIT = 1` - MessTech's ratio, not IC2's 2 mB/HU `huOutputModifier`), same `ic2hotcoolant`
  out, refund if the hatch cannot take it (no dupe/loss). Live `addEmitHeat`/`isFluidCooled`: vents
  (`ItemReactorVent` / `ItemReactorVentSpread`) feed removed heat to the buffer, MOX (`ItemReactorMOX#getFinalHeat`)
  doubles output above 50% heat; not mode-gated per component. Dry mode: half the buffer back on the core
  (`addHeat(huOutput / 2)`).
- **A locked slot with a full durability component is never pre-emptively output** (P21): only an already damaged
  component is salvaged before a predicted-destroying cycle; a fresh one dying next cycle = wrong layout, so swapping
  cannot help -> soft-stop instead of eating inputs.
- **Explosion limit is a config** (`Config.machines.reactor.REACTOR_IC2_EXPLOSION_POWER_LIMIT`, default 45 = IC2's
  `protection/reactorExplosionPowerLimit`, was hardcoded `45.0F`): clamps summed component influence before the DE
  power scale (`REACTOR_EXPLOSION_DE_POWER_LIMIT`, 40). `explodeReactor()` also clears every page's heat
  (controller TE + heat store survive `explodeMultiblock()` for the rest of the tick).
- Controller face: GoodGenerator's neutron activator art (`icons/NeutronActivator_Off` / `_On` + two optional glow
  layers, gregtech assets, five animated 16x16 frames, `frametime: 8`) over the casing already under the face
  (`Casings.AssemblyLineCasing`), other five `Casings.AssemblerMachineCasing`; overlay only, base layer unchanged
  (the activator would otherwise bring its own casing, `getCasingTextureForId(49)`); art = 12x12 panel in a two pixel
  transparent border where the casing shows through.
- Tooltip `machine.mtreactor.tooltip.*`, TST style: `desc` + flavour, then `§6` groups 结构 / 堆芯 / 发电 / 细节 with
  `addSeparator()`; colours in the lang text (`§b` values, `§c` danger thresholds, `§e` hatch tiers) -> one
  `addInfo(translate(key))` per line, structure block / `toolTipFinisher` untouched. Reuse this layout + key naming.
  No muffler hatch line: never accepted, and the old line advertised a hatch that could not be placed usefully.
- Data stick copy (`MTReactorAccessHatch implements IDataCopyable`), GT5U's `MTEHatchOutputBus` /
  `MTEHatchConfigurableBase` pattern: left click with an `ItemList.Tool_DataStick` saves, right click loads, constant
  `"type"` (`DATA_STICK_DATA_TYPE`) checked on paste; safe on a GT machine block (`MaterialMachines` is
  `setRequiresTool()`, wrench harvest tool).
- Payload = **settings only**: version (`ver`), source page count (`page`), sparse `locks` of
  `{slot, threshold, item}`. **Components are never stored or written** - a paste touches only this hatch's lock
  state (`mSlotState` / `mSlotMemory`), an unlocked slot is unlocked here, a page this hatch lacks keeps no lock; an
  empty locked slot is reported (`copy.empty_slots`) and works once the component is put in.
- **Component type decides where a lock lands, not the slot number** (`remapLocks()`): the same parts sit in other
  slots across layouts, so a slot-number replay locked the wrong slots. Three passes per entry: (1) a slot already
  holding that type (the only inventory read), (2) its original slot number if it carries no other lock, (3) any
  other free slot on that page. A locked occupied slot is never overwritten; an unfittable lock is dropped and
  reported (`copy.remap_dropped`); `copy.remapped` = locks applied over pages.
- Do not reintroduce: (a) storing components and writing them into the target (not a settings copy), (b) type
  matching that *skips* mismatches (locked nothing; paste depended on the inventory). Type-first placement only
  decides *where* a lock lands (then slot number, then any free slot), so no entry is lost across layouts.
- A paste that replays nothing logs (`MessTech`, WARN) entries carried, `loadItemStackFromNBT` survivors and usable
  pages (a bare JVM cannot resolve Forge item ids, so this is the field diagnostic).
- Pages map 0..N-1 one to one; a smaller hatch ignores pages it lacks (`copy.pages_dropped`); the version field
  refuses an earlier layout's stick (`copy.invalid`) rather than half apply it. The stick validates no tier - the
  controller does (`MTReactor.checkAccessHatchTier()` caps the access hatch tier with the heat control hatch tier),
  so a large-hatch stick onto a lower tier one is legal and just drops pages.
- **Meltdown = Draconic Evolution's reactor explosion, ported** (`MTExplosionDE` + `MTExplosionDETrace`, 1:1 from
  `tmp/Draconic-Evolution-master`): one block ring per tick out to `power * 10` blocks, one trace per ring block
  blasting its whole vertical column - not IC2's `ExplosionIC2` (a 450 power explosion fires ~25 million rays and
  freezes the server before the first block breaks). DE's process has no visual: it fires the fireball from the tile
  entity (`TileReactorCore#goBoom` sends `(int) (power * 10F)`, the client answers
  `Particles.ReactorExplosionParticle`); MessTech has no packet channel -> synced entity `MTEntityDEBlast`, drawn by
  `MTDEBlastRenderer`, both documented with DE's own line numbers, for every `MTExplosionDE` (meltdown, bow's DE
  mode), boom client-side at tick 3 - where DE's particle plays its sound.

### MTBabyAssembler (Small Assembler)

- Modular Project controller using `RecipeMaps.assemblerRecipes`. The 6×3×3 shape uses offsets `(1, 1, 0)`.
  `A` is `SolidSteelMachineCasing` or an item input/output bus, fluid input hatch, standard/multi-amp energy hatch or module hatch.
  Formation requires an input bus, output bus and at least one accepted energy hatch. Multi-amp hatches use
  `HatchElement.MultiAmpEnergy` with an additional nominal amperage limit of 64 A. Laser tunnels are rejected.
- The four `B` positions must share one `pipe` channel tier, using the GT autoclave's bronze, steel, titanium and
  tungstensteel pipe casings (tiers 1–4). Duration is `1/3 × 0.75^pipeTier`, EU/t is `0.85×`, and module bonuses
  multiply those factors. It uses lossy overclocking and the modular base's default single parallel.
- `MTBabyAssembler.RECIPE_TIER_BONUS` allows recipes up to two tiers above the highest energy hatch, before discounts.
  Both the recipe check and GT's tier-skip limit use that allowance. The actual input budget still uses full amps
  at the installed voltage. A single standard hatch supplies one amp. The controller is registered at 32485.

### MTLargeProcessingFactory (LPF, ported from GT++ 5.09.51.242)
- Port of `MTEIndustrialMultiMachine` (deleted from GT5U by PR 4384). Extends `MTModuleMultiMachineBase`: base parallel
  `2 × GTUtility.getTier(getMaxInputVoltage())`, duration ×1/3.5 ("250% faster"), EU ×0.8; a parallel module **adds** to
  the base (`isModuleParallelAdditive()`), speed/EU modules multiply the base.
- Three machine modes (metal / fluid / misc) × circuit 20/21/22 select one of nine recipe maps (`POOLS`).
  `getRecipeMap()` is null and a custom `ProcessingLogic` picks the pool from the found circuit, dropping
  `CompressionTierKey` recipes like the original; `getAvailableRecipeMaps()` returns all nine for NEI.
- The mode switch has both routes the original had: the screwdriver (`onScrewdriverRightClick`, metal → fluid → misc,
  chat line) and the MUI2 GUI button via `getGui()` → `withMachineModeIcons(...)` (`GTGuiTextures`) - the GUI only draws
  that button when *its* icon list is filled, while `setMachineModeIcons()`/`GTUITextures` here is the dead MUI1 list.
  Single recipe locking is off (`supportsSingleRecipeLocking()` = false, lock button dropped): with a null recipe map
  `ParallelHelper` never builds a `SingleRecipeCheck`, so GT's inherited screwdriver toggle could only pretend to lock.
- Misc mode keeps the GT++ solidifier hatch: `checkRecipeForCustomHatches` feeds its mold + circuit 22 to the logic and
  `getStoredFluidsForColor` hides that hatch's own fluid from the pool search. Like the original, input separation is on
  by default (`getDefaultInputSeparationMode() = true`), so each input bus (and the solidifier hatch) is matched on its own.
- Structure: 3×3×3 shell of GT++ Multi-Use Casing (`Casings.MultiUseCasing`, texture id 98), 6 casing minimum; every
  casing takes the IO hatches, the energy hatch, the muffler and the module hatch (`MTModuleHatchElement.Module`).
- Pollution 400 / 400 / 600 gibbl/s per mode (GT5U's removed `PollutionConfig` defaults). Controller faces are the GT++
  `industrialMultiMachine(Active)` PNGs copied to `assets/messtech/textures/blocks/iconsets/controllerFaces`. GT5U had no
  recipe for it, `GTRecipes#addLegacyMachineRecipes()` adds the assembler one.

### MTLargeEssentiaGenerator (LEG, ported from GoodGenerator 5.09.51.242)
- Port of `MTELargeEssentiaGenerator` (deleted from GT5U by PR 4387). Extends `MTGeneratorMultiBase` with wireless
  output **hard off** (`setEnableWirelessFunc(false)` in the constructors and after every structure check).
- Structure 9×9×3 (offsets 4,0,4): 25 Essentia Diffusion Cells (`Loaders.essentiaCell`) + Magic Casing + TC amber bricks
  (`ConfigBlocks.blockCosmeticOpaque:1`) + arcane stone bricks (`blockCosmeticSolid:7`). The cells are one
  `ofBlocksTiered` element wrapped in `GTStructureChannels.LES_ESSENTIA_CELL`, so **all 25 must be the same tier**
  (like the Large Essentia Smeltery) and a blueprint can pick that tier with the `essentia_cell` sub-channel; stable
  points 1/2/5/10 and the hatch cap EV/IV/LuV - Grandmaster cells (meta 3) remove the cap (`mTierLimit =
  Integer.MAX_VALUE`). EU per essentia unit = base fuel value × auxiliary fluid multiplier × `mStableValue / 25`.
  `checkMachine` resets the tier field before `checkPiece` and derives both numbers from it afterwards.
- Exactly one dynamo hatch, normal / multi-amp / **or laser** (`HatchElement.Dynamo.or(ExoticDynamo).or(LaserSource)`):
  `getVoltageLimit()` / `getAmpLimit()` follow it, `lEUt` is `voltage × amps` as a long, so the per-tick output can pass
  the MAX tier voltage. The original rejected laser hatches (`checkNoLaser`); allowing them is intentional here, so the
  multi-amp/laser output is what "generates past MAX" means. Wireless output stays off. Fuel table =
  `assets/messtech/data/essentia.json` (GoodGenerator's file) through
  `MTEssentiaEnergyData`. The generator starts a one-tick cycle only when `convertEssentia(...)` produces power.
  Stored energy in `mLeftEnergy` can finish discharging after the fuel runs out. With no remaining output it clears
  progress and efficiency. While idle it also checks every 20 ticks for refills from TC and ME essentia tiles.
- Hatch counts are checked by hand in `checkMachine` (the structure hatch element is a preview filter only, see
  `GT5U-NOTES.md` §4): exactly one input hatch, exactly one dynamo, at least one essentia hatch; errors are
  `machine.leg.structure.error.*`.
- Upgrades: right-click the controller with `MTEssentiaUpgradeItem` meta 1..9 to set its category bit (`mUpgrade` starts at
  1 = NORMAL); the bits go to every essentia hatch's `mState`. `MTEssentiaHatchTileEntity` (own block
  `MTEssentiaHatchBlock`) holds 1,000 essentia, pulls one unit per tick from adjacent TC tubes, right-click locks it to
  a jar's aspect / empty hand clears it.
- **ME essentia input hatch** (`MTEssentiaHatchMETileEntity` / `essentiaHatchME`, a subclass of the normal hatch, only
  registered when **Thaumic Energistics** is loaded via `MTThaumcraftME.register()`): an `IGridProxyable` AE network
  device (one channel); right-click with an essentia container marks the aspect as on the normal hatch, empty hand opens
  its ModularUI2 GUI. Every tick it extracts up to the configured limit (`maxInput`, NBT, default 64) of that aspect from
  the network's essentia monitor (`getMEMonitor(AEEssentiaStackType.ESSENTIA_STACK_TYPE)` +
  `extractItems(..., MachineSource)`) and stores it like any other essentia hatch, so the LEG burns it unchanged. The GUI
  shows stored/capacity, network online state and the marked aspect, and has a clear-filter button
  (`registerSyncedAction`).
- ME hatch capacity is per hatch (`capacity` + `maxInput` in the tile entity NBT, default 1,000): the HV assembler
  recipe (normal essentia hatch + AE parts) makes the default one; the **int-capacity upgrade** is a UV assembler recipe
  (1× ME hatch + 4× KekzTech ichor essentia jar + 8× ThE essentia storage bus + 64× UV circuit, 60 s) whose output item
  carries `capacity = maxInput = Integer.MAX_VALUE` in its NBT. Like GT's ME hatches (`setItemNBT`), the block copies
  those settings into the dropped item (`onBlockPreDestroy` -> `getDrops`) and reads them back on placement
  (`onBlockPlacedBy`), so breaking and replacing does not lose the upgrade; `MTEssentiaHatchMEItemBlock` shows both
  numbers in its tooltip. `dependencies.gradle` has ThE as `compileOnly` + `runtimeOnlyNonPublishable` (KekzTech ships
  inside GT5U: `kekztech.common.Blocks.jarIchor`).
- Thaumcraft is a hard dependency (`required-after:Thaumcraft` in `@Mod`, `compileOnly thaumcraft:...:dev` in
  `dependencies.gradle`). Hatch block/item, upgrade item textures (`textures/items/upgradeEssentia/`) and the hull texture
  come from GT5U 5.09.51.242 (the PRs deleted Java, not PNGs).

### MTSmallEssentiaSmeltery (小型源质冶炼厂)

- One input unit is one item or 1000 L of fluid. Diffusion cell levels 0–3 set the initial input count to
  1/4/16/64 and the base time per essentia point to 32/16/8/4 ticks.
- Overclocking uses total input EU/t, starting at 480 EU/t. Each overclock uses 4× the EU/t and divides the time
  per point by 2, or by 4 with advanced alchemical constructs. The fractional time determines how many extra
  inputs fit within 1 tick, or within 128 ticks in batch mode. Mixed inputs also have to fit the remaining
  essentia point budget. The final duration rounds up once, using the actual essentia output.

### MTSmallMolecularArcaneAssembler (小型分子奥术装配室)
- Thaumic Energistics' Arcane Assembler rebuilt as a GT multiblock, but pattern-driven instead of knowledge-core/vis-P2P:
  its recipe pool `MTArcaneAssemblyRecipes.arcaneAssemblyRecipes` (`mt.recipe.arcaneassembler`) is a plain GT recipe map
  used for the NEI pages only, and actual crafting is triggered by AE2 encoded patterns in the machine's
  `MTEHatchPatternAccess` (样板访问仓). The pool is filled at `GTRecipes.loadRecipes()` (FMLLoadComplete) from
  `ThaumcraftApi.getCraftingRecipes()`; each GT recipe keeps the vis cost in metadata (`ARCANE_ASPECTS`, whose
  `RecipeMetadataKey.drawInfo` writes the NEI line `Aer: 8 Ignis: 8`, omitting unused aspects) and its research keys in
  `ARCANE_RESEARCH`.
- Conversion rules: one item per grid cell (Thaumcraft ignores the template stack size), `Object[]`/`ArrayList` cells
  become `OreDictItemStack` when they are the live `OreDictionary` list (otherwise item alternatives), damage 32767
  stays a GT wildcard, container items are appended as outputs, and the primordial pearl (`itemEldritchObject` meta 3)
  is encoded as GT's zero-size "must be present, never consumed" input. `ArcaneWandRecipe` / `ArcaneSceptreRecipe` are
  enumerated over `WandCap.caps × WandRod.rods` with their dynamic NBT outputs, aspect costs and research keys
  (`CAP_*` / `ROD_*` / `SCEPTRE`, wood + iron excluded for wands). Every converted definition is also kept in
  `MTArcaneAssemblyRecipes.DEFINITIONS` for the pattern matching (`findRecipeForPattern`, `unconsumedInputs`).
- Pattern matching: a pattern must describe one operation or a whole multiple of the same recipe.
  After dividing the declared stack counts by that multiple, the inputs must fill the recipe's slots and every
  pattern output must be one of its results. The hatch verifies the CPU actually supplied all the declared operations.
  The hatch advertises only matching patterns and rejects a dispatch if its supplied materials do not match.
  Both AE crafting patterns and processing
  patterns are accepted: the pool is a GT recipe map (not a vanilla `IRecipe`), so pattern terminals encode it as a
  processing pattern, and the machine's `isCraftable` filter must not exclude those. Non-consumed inputs (catalysts,
  e.g. the Primordial Pearl) are still a slot of the recipe, so they have to be encoded in the pattern as well (NEE's
  default "non-consumable ingredients" setting omits them; the hatch tooltip calls this out). Because AE's crafting CPU
  only knows the pattern, it will still extract that catalyst from the network before pushing the job - the machine
  cannot tell AE "I already have it locally". When it starts a batch the machine scans its own input buses
  (`inputBusesContainAll`): when the buses hold the catalyst, the machine keeps that local copy and immediately returns
  the AE-provided copy to the network; otherwise the AE copy is the catalyst for the job and is returned once it
  finishes. The hatch groups accepted material by encoded pattern and exact ingredient variant. Removing a pattern
  leaves its accepted materials available to finish. Breaking the hatch first refunds to ME. If the network cannot
  receive everything, `ArcaneRefundData` keeps the remaining long quantities in the world. Place the dropped hatch
  in the same save and reconnect it to ME to redeem the ticket. See `machine-pattern-integration.md`.
- Buffer: six primal aspects in centivis (100 CV = 1 vis). Capacity per aspect = the controller-slot wand / sceptre's
  `getMaxVis`, using the same `ItemWandCasting && !isStaff` predicate as the arcane workbench slot, so 法杖/权杖 work
  and 手杖/手权杖 do not. Without one the controller waits with the "请放入法杖/权杖！" result. Swapping in a smaller
  wand clamps the buffer to its capacity. If one operation costs more than that capacity, the materials wait in the
  hatch and the controller reports insufficient capacity.
- Refill: starts at one point per primal aspect per tick at 1A EV. Each voltage overclock doubles the rate and the
  working amperage scales it linearly. Each point still costs 2048 EU. The refill draws available stored EU and keeps
  the running job's EU/t in reserve. The recipe check can spend this tick's remaining refill allowance to cover a
  waiting recipe's first operation.
- Batch size is the minimum of the available complete sets of inputs and the stored amount of each required aspect
  divided by its per-operation cost. Recipes without an aspect cost use the buffered materials to size the batch.
  At startup the controller debits the corresponding materials and aspects. The base time and power are 100 ticks
  and 2048 EU/t per batch. Each overclock multiplies EU/t by 4 and halves the duration down to 1 tick, within the
  energy hatches' average voltage and total input power. Progress advances when the full tick's energy is available.
  Buffered materials, in-progress work and undelivered outputs survive world/chunk reload. Old controller-side
  queues are finished from the costs and outputs already recorded in the save. The controller returns results
  and non-consumed inputs through the accepting hatch, keeping any remainder for retry.
  Research gating uses
  `ThaumcraftApiHelper.isResearchComplete(ownerName, key)` against the machine owner (its placer); a machine without a
  real owner (GT's "Player" fallback) is not gated. The pool is created in `MTMachineLoader.loadMachines()` (postInit)
  via `MTArcaneAssemblyRecipes.init()`, so its NEI recipe category belongs to MessTech; the recipes are converted at
  load complete.
- Structure 5×5×5 (offsets 2,2,0): the 44-block Magic Casing frame ('A') accepts the energy hatch and input bus (the  pattern access hatch itself is an input bus), 0-42 casings remain; the shell ('B') is Thaumcraft warded glass
  (`blockCosmeticOpaque` meta 2): 53 blocks, because the front-face centre 'B' is the controller. `ofTileAdder` claims
  every unowned `TileOwned` warded glass for the machine owner, and the adder checks block + meta explicitly because
  `ofTileAdder` itself accepts any tile entity (arcane doors/warded wooden devices are `TileOwned` too). At least one
  pattern access hatch is required (`...error.need_pattern_hatch`). Maintenance is not wired (the MT base disables
  maintenance checks). Controller texture = Magic Casing with the LPF `industrialMultiMachine(Active)` front overlay. The
  GUI lists the six buffers in the terminal text area. The machine implements `RecipeMapWorkable`, so it is registered as
  the NEI catalyst of its pool.
- Recipe and research: the machine itself is an infusion item only (no GT assembler recipe; the pattern access hatch has
  one). `MTThaumcraftResearch#registerArcaneAssembler` adds the `messtech.arcaneassembler` node to the MessTech tab at
  (2,0), parent Thaumcraft's `INFUSION`, visible, with an intro page, the infusion recipe page (instability 8; EV hull
  centre; components: magic casing, Thaumium ingot, charm, EV emitter, essentia jar, an AE2 processor; aspects
  Praecantatio 128, Machina 256, Motus 64, Cognitio 32, Order 64) and a usage page.
- `MTEHatchPatternAccess` (样板访问仓, `MT_ID + 82`, crafting recipe: EV assembler): extends `MTEHatchInputBus` (EV, 25
  pattern slots = `(tier + 1)^2`, the slot count the inherited GUI derives from the tier, so a custom count would crash
  the GUI; sorting/filter off, only valid arcane patterns insertable, `allowPutStack`/screwdriver overridden so pipes and
  the inherited toggles cannot bypass that) and is the machine's AE2 node - it implements `IGridProxyable` +
  `ICraftingProvider` with its own `AENetworkProxy` (the same proxy setup as GT's `MTEHatchInputBusME`; the controller
  itself has no grid proxy), so ME cables connect directly to the hatch. It registers its valid patterns via
  `provideCrafting`, the AE crafting CPU extracts the ingredients and calls `pushPattern`, the hatch hands the job to
  `MTSmallMolecularArcaneAssembler#pushArcanePattern` and reports `isBusy` while the machine crafts. Finished/leftover
  stacks are injected with `injectIntoNetwork`. Pattern changes are posted as `MENetworkCraftingPatternChange` and
  retried every second until a live grid accepted the event (power/boot/channel events also re-flag them). Textures:
  Magic Casing `getCasingTexture()` with GT5U's `OVERLAY_HATCH_PATTERN_PROVIDER` on the front, i.e. the Large Molecular
  Assembler's pattern provider hatch icon; the inherited generic bus description is replaced by the hatch's own tooltip.

### Thaumcraft research tab (混乱科技 / MessTech)
- `MTThaumcraftResearch` registers its own `messtech` category (`ResearchCategories.registerCategory`, run from
  `CommonProxy#postInit` after Thaumcraft's own postInit thanks to the hard dependency) and research entries with
  the LEG recipes. The blank upgrade uses two arcane crafts to fit ten inputs. A balanced shard over the slate makes
  the MessTech upgrade base (10 Ordo), then the base fills the center of the original grid (40 Ordo remaining).
  Each of the nine upgrade infusions adds one themed pedestal item to distinguish it from the original recipe.
  Keys are `messtech.*`, lang keys `tc.research_name.<key>` /
  `tc.research_text.<key>[/.<n>]` (the page texts are the ones GT5U removed in PR 4387, both languages).
- GT5U's Large Essentia Smeltery research still owns the cells and the magic casing recipes, so they are duplicated here
  on purpose: the LEG tab has to be craftable on its own.
- Tab icon `MTResearchTabIcon` (client): uploads a `DynamicTexture` under `MTThaumcraftResearch.TAB_ICON` - the Chaos
  Matter gear (`materialicons/chaos/gearGt.png`, nearest-neighbour to 32×32) plus an overlay animation (ten hue-cycling
  sparks orbiting it and a pulsing halo ring), redrawn every other client tick from the FML client tick bus.

### Machine tooltips (house style)
- One `addInfo(translate(key))` per line, keys `<namespace>.tooltip.desc` / `.flavour`, then two or more
  `.<group>.header` + `.<group>.<bullet>` groups with `addSeparator()` between them, then `.details` / `.details.hint`.
  The look lives in the lang text: `§6` heading ending in a colon, `§7· ` bullets (the space is part of the style),
  `§b` values, `§e` tiers/hatches/coils, `§c` dangers, `§a` buffs, `§d` details. No colour code or concatenation in
  Java, no `§r`, no passing one key's text into another key as an argument; structure block calls stay
  byte-identical, and a hardcoded English machine type moves into `<namespace>.machinetype`.
- Tooling `tools/mttooltip` (gitignored like every harness): `machines.py` = refactored machines, key namespaces,
  frozen `beginStructureBlock` arguments; `verify_tooltips.py` enforces the style (Java layout, lang text of every
  line, placeholder/`%` handling, frozen structure block, no orphan tooltip key); `merge_fragments.py` splices a
  pending `tmp/mttooltip/frag_<id>.{zh,en}.lang` into both lang files and deletes keys no Java file references.
- Chinese terminology: proper nouns (blocks, casings, hatches, buses, coils, fluids, items) verbatim from the GTNH
  Chinese localisation under `../tmp/Translation-GTNH`: `GregTech_zh_CN.lang` plus per-mod overrides in
  `config/txloader/forceload/<Mod>[<id>]/lang/zh_CN.lang` (`GregTech[gregtech]`, `GregTech[tectech]`,
  `GregTech[goodgenerator]`, `GregTech[gtnhlanth]`, ...). `python tools/mttooltip/zh_terms.py lookup <regex>` searches
  it, `... check` fails on a wrong variant of a canonical name and on a raw code identifier in the text - it caught
  相干性保持 -> 相干性维持等离子导管, 电磁隔离外壳 -> 电磁隔离机械方块, 和平执行外壳 -> 和平执行机械方块,
  凝聚态转化线圈 -> 凝聚态物质转换线圈, 极寒凛冰 -> 极寒之凛冰, 数据棒 -> 闪存, 纯化水 -> 净化水,
  奇点纳米收容总线 -> 奇点纳米蜂群收容总线, 消音仓 -> 消声仓.

### MTChemicalTwister
- `MTMachineLoader` registers the double helix controller as `MTItemList.MTChemicalTwister` (32497,
  `MTChemicalTwister`). The assembler recipe and chemical recipe page use this entry. Both tiers fit a 17×17×17
  box with controller offset `(8, 8, 0)`. The [standalone preview](chemical-twister/preview.html) exports each tier
  in the same top-down order used by `transpose` in `createStructureDefinition`.
- `MTChemicalTwisterLegacy` retains ID 32433, internal name `Large Chemical Twister` and both original layouts
  (450 / 403 blocks). Its `newMetaEntity` keeps the legacy type. Each class caches its own definition for checks,
  hints and survival construction. Both use the same processing, modes, heat and NBT logic. The legacy tooltip calls
  GT5U's `addStructureDeprecatedLine()`, so NEI omits the old controller from recipe catalysts. In `GTRecipes` the
  old controller alone crafts into one new controller. Conversion is one-way and requires rebuilding the structure.
- The new level 1 tower uses 315 containment field machine casings (`A`), 112 `compactFusionCoil` meta 3 blocks
  (`B`), 320 matching heating coils (`C`) and 338 chemically inert machine casings (`D`). Level 2 uses 541 `F`,
  376 `G`, 20 `H`, 104 `I` and 112 `J`. Including the controller, the totals are 1,086 and 1,154. Any `D` or `H`
  accepts hatches or buses. The preview highlights 20 convenient sites per new tier, eight around the controller
  and three on each side of the base.
- Face + `getCasingTexture()` = **the formed structure**, not the mode. Level 1: GT LCR face
  (`createTextureWithCasing`, four `OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR*` overlays, idle/running + glow) on
  `Casings.ChemicallyInertMachineCasing` (element `D`, also the LCR's casing). Level 2: GT++ QFT face (four
  `TexturesGtBlock.oMCAQFT*` icon containers) on `Casings.BulkProductionFrame` (`blockCasings2Misc:12`, element `F`) -
  概率毁灭者 looks like the QFT its recipes come from; the published casing keeps it a proper GT face.
- Element `C` = `GTStructureChannels.HEATING_COIL.use(activeCoils(ofCoil(this::setCoilLevel, this::getCoilLevel)))` -
  EBF wiring: `coil` channel (StructureLib can hint/register tiers), active-coil bookkeeping, GT coil element (rejects
  mixed-level rings). API: `getCoilLevel()` / `setCoilLevel(HeatingCoilLevel)` (what `ofCoil` calls), `getCoilHeat()`
  (raw `HeatingCoilLevel#getHeat()`), `getHeatingCapacity()` (heat limit for recipes).
- `checkMachine`: forgets coil level, heat *and* structure level; missing coil -> GT's
  `StructureErrorRegistry.COIL_LEVEL_NOT_ENOUGH`; then
  `getHeatingCapacity() = getCoilHeat() + 100 * (GTUtility.getTier(getMaxInputVoltage()) - 2)` (EBF formula, MV the
  neutral tier: cupronickel = 1701 K on LV energy, 1801 K on MV).
- Level 2 (概率毁灭者): `structure_tier2` = piece `tier2`, same bounding box/controller spot as level 1 (`8, 8, 0`
  offsets work for both). Each definition has one element map shared by both tiers. Level 1 uses A-D and level 2
  uses F-J. F `BulkProductionFrame`, G
  `QuantumForceTransformerCoilCasing`, **H `SpaceTimeContinuumRipper` + that piece's hatches**, I
  `SpaceTimeBendingCore`, J `ForceFieldGlass`. Level 1 keeps the EBF formula and coil error. Level 2 has no heating
  coil and runs at `MTRecipeMaps.QFT_PROBABILITY_DESTROYER_HEAT = 12601` (Hypogen); `checkMachine` checks level 2
  first, speculatively (`null` error list).
- Modes: `totalMachineMode() = 3` (0 化学扭曲, 1 概率毁灭者, 2 蜂窝处理者); base class adds GUI button, NBT round-trip,
  Waila line, screwdriver (`onScrewdriverRightClick`, refused while running) switches. `getRecipeMap()` =
  `MTRecipeMaps.combProcessingRecipes` (mode 2) / `MTRecipeMaps.qftProbabilityDestroyerRecipes` (mode 1) /
  `MTRecipeMaps.MTChemicalTwisterRecipes` (mode 0); `getAvailableRecipeMaps()` lists all three (NEI catalyst on every
  page). Mode 1 and 2 recipes need level 2 -> a switch without the tier-2 structure gives `insufficientMachineTier(2)`;
  mode 0 still runs there (level 2 >= 1, heat 12601). `construct`/`survivalConstruct` build the selected mode's piece.
- Mode cycle gate (`nextMachineMode()`): 0 -> 1 -> 2 -> 0, but mode 2 needs the level 2 shell - below it the cycle
  skips 2 (0 <-> 1) and the screwdriver prints `machine.largechemicaltwister.mode.comb_requires_tier2`. Both the
  screwdriver and the GUI button go through `nextMachineMode()`, so the gate holds for both; `mStructureLevel` is the
  client-synced value, and a machine left in mode 2 by a broken structure reports `insufficientMachineTier(2)`.
- Level in NEI preview / build hints: trigger stack size (`MTChemicalTwister.STRUCTURE_LEVEL_TIER2 = 2`: 1 = level 1,
  >= 2 = level 2), mode as fallback - GT's usual structure tier switch (PCB Factory picks 1/2/3 the same way). Hence
  BlockRenderer6343's **Tier slider**: BR6343 calls `construct()` with `stackSize = 1, 2, 3, ...` until the world stops
  changing (`ObserverWorld#estimateTier`), slider up to the highest tier that changed, rebuild via
  `survivalConstruct(getBuildTriggerStack(), ...)` / `construct(trigger, false)`; 2 = 概率毁灭者 / 蜂窝处理者 shell,
  1 = level 1. Own "Heating Coil" channel slider (coil element channel wrapped) can exceed 2 - any value >= 2 is level 2.
  No mixin, no extra dependency on BlockRenderer6343; hologram projector same rule (scroll to tier 2).
- Client: `getUpdateData()` returns `mStructureLevel`; GT's `BaseMetaTileEntity` compares it every tick server side
  (`handleUpdateDataChangeServer`), sends `CHANGE_CUSTOM_DATA` on change, writes it into the tile data packet
  (`tileWriteToStream`, read back as `receiveClientEvent(..., buffer.readByte() & 0x7F)` at chunk load), calls
  `onValueUpdate(byte)` - nothing else works, `MTEMultiBlockBase#checkStructure` returns early on the client. Masked
  with `0x7F`, so keep it below 128 (here 0/1/2). Previews publish their own level: `construct`/`survivalConstruct` call
  `updatePreviewStructureLevel(trigger)` (*formed* machine skipped); BR6343's dummy multiblock (never ticked,
  `DummyWorld.isRemote` even `false` -> GT sees server side) learns the tier only from the trigger.
- 概率毁灭者 pool (`mt.recipe.qft_probability_destroyer`, NEI name `概率毁灭者(QFT)`): independent copy of
  `RecipeMaps.quantumForceTransformerRecipes`, filled by `MTRecipeMaps.populateQftProbabilityDestroyerRecipes()`
  (`MTClientRecipePools` on the client's first tick, `CommonProxy.serverStarted` on a server, both idempotent) with
  **all item and fluid output chances at 10000 = 100%**,
  `metadata(CHEMICAL_TWISTER_STRUCTURE_LEVEL, 2)`, `specialValue(12601)` (QFT recipes carry the focus tier in
  `mSpecialValue` via `GTRecipeMapUtil.SPECIAL_VALUE_ALIASES`, read as heat here, hence explicit), QFT catalyst as a
  **non-consumed input** (stackSize 0: required in the bus, never consumed), QFT metadata for NEI. Page:
  `maxIO(9, 9, 9, 9)`, `LargeNEIFrontend`, height 166, MessTech logo.
- Fluid mode (QFT parity, 5.09.54.264 `MTEQuantumForceTransformer`): plain (non-sneaking) wire-cutter right-click toggles
  `mFluidMode` (NBT `mFluidMode`; sneak+wire cutter stays GT's batch-mode toggle, so the plain click was free - modes
  themselves stay on the screwdriver). Only 概率毁灭者 uses it: `createProcessingLogic`'s `createParallelHelper` installs
  `MTParallelHelper#setOutputConversion`; item outputs with a material
  association are dropped from the item outputs and emitted as fluids instead - 1 item = `INGOTS` (144 mB) of
  `mStandardMoltenFluid` when present, else 1000 mB of `mFluid`, GT5U QFT's exact rule - x parallel and x GT's chance
  multiplier; the recipe's own fluid outputs stay unchanged. Nothing renders the flag, so no client sync; chat feedback
  keys `machine.largechemicaltwister.fluid_mode.enabled/disabled`, tooltip line `machine.chemicaltwister.tooltip.modes.fluid`.
  Void protection checks converted fluids alongside native fluids. Only unconverted items need item bus space.
- 蜂窝处理者 pool (`mt.recipe.comb_processing`, NEI name `蜂窝处理` / `Comb Processing`, icon = the new
  `MTItemList.MTCombProcessingModule`): converted from the comb recipes of `RecipeMaps.multiblockChemicalReactorRecipes`
  by `com.MessTech.common.recipe.MTCombProcessingRecipes` (`populateCombProcessingRecipes()`, re-runnable, called from
  `GTRecipes.loadRecipes()` at FMLLoadComplete - both sides, after GT's and NHCoreMod's postInit - once more from
  `MTClientRecipePools` on the client's first tick, and again from `CommonProxy.serverStarted` as the usual fallback).
  Source recipes: GT5U's `ItemComb.addProcessGT` (via
  `GTRecipeConstants.UniversalChemical`) and NHCoreMod's `ChemicalReactorRecipes#multiBlockOnly` indium ones; recognised
  by a `beeComb` item input. Conversion, per recipe: **inputs** = the module (stackSize 0, first, never consumed) +
  `4` of the comb (base comb count normalised to 4, everything else - acids, catalyst dusts, circuits - dropped);
  **item outputs** = base amounts x4 (`crushedPurified` "洁净粉碎X矿" replaced 1:1 by the `mMacerateInto` material's
  dust, other items as-is) plus one extra base amount at 50% chance; **nuggets** (neutronium/osmium/platinum/iridium
  comb recipes) become the material's molten fluid (1 nugget = 16 mB) with the same x4 + 50%; **fluid outputs** kept
  unchanged (the acidic metal solutions); **indium comb** is a pinned special case: 4 indium combs -> 12 indium dust +
  50% of 3 indium dust, no fluid product (NHCoreMod's 72000 mB lead-zinc solution is dropped); **time** x4, **EU/t** x4
  (one tier up, e.g. HV -> EV); `metadata(CHEMICAL_TWISTER_STRUCTURE_LEVEL, 2)` and `specialValue(12601)`. One recipe per
  comb: GT's collision check keys by input items ignoring stack sizes, so a second recipe with the same comb would never
  be found - the first pool entry wins and the rest are logged (NHCoreMod's four indium comb recipes collapse into one,
  its converted duration/EU/t comes from the first of them). Page: `maxIO(4, 6, 0, 2)`, default frontend, MessTech logo,
  `HeatingCoilSpecialValueFormatter`.
- `MTItemCombProcessingModule` (`蜂窝处理模块` / `Comb Processing Module`): plain `Item` in
  `common/items/MTItemCombProcessingModule.java`, registered by `MTItems.registerItems()` (`CombProcessingModule`),
  texture `assets/messtech/textures/items/comb_processing_module.png` (512x512 source, used as-is), no crafting recipe
  on purpose. It is the mode 2 catalyst and the pool's NEI display stack.
- Recipe level: `MTRecipeMaps.CHEMICAL_TWISTER_STRUCTURE_LEVEL` (`RecipeMetadataKey<Integer>`, `drawInfo` draws
  "Required Structure Level: N"; absent = `MTRecipeMaps.DEFAULT_CHEMICAL_TWISTER_STRUCTURE_LEVEL = 1`), checked *before*
  the heat; too big -> `CheckRecipeResultRegistry.insufficientMachineTier(requiredLevel)`.
- `createProcessingLogic()`: heat requirement (`mSpecialValue`) above the available heat ->
  `CheckRecipeResultRegistry.insufficientHeat(...)`; heat recipes overclock through the EBF's
  `.setRecipeHeat(...).setMachineHeat(...).setHeatOC(true).setHeatDiscount(true)`; `mSpecialValue == 0` (e.g. the
  template's assembler recipes) keeps standard overclocking. Heat -> scanner/sensor card/metrics via `getExtraInfoData`,
  key `GT5U.EBF.heat.s`.
- Registered as `MTItemList.MTChemicalTwister` by `MTMachineLoader` (lang key `machine.largechemicaltwister.name`) with
  its own map `MTRecipeMaps.MTChemicalTwisterRecipes`. A normal GT map registers itself: `MTRecipeMap` ->
  `RecipeMap.ALL_RECIPE_MAPS` (duplicate names throw) + default `RecipeCategory` = NEI page. Tab
  `mt.recipe.chemicaltwister` (lang keys in `en_US`/`zh_CN`), icon
  `neiHandlerInfo(setDisplayStack(MTItemList.MTChemicalTwister.get(1)))`; NEI catalyst automatic -
  `MTEMultiBlockBase` is a `RecipeMapWorkable` (via `IControllerWithOptionalFeatures` -> `IRecipeLockable`) and
  `MTChemicalTwister.getRecipeMap()` returns it. `MTRecipeMaps` class-initialised from `GTRecipes.loadRecipes()`
  (FMLLoadComplete), before NEI loads its plugins on world enter;
  `neiSpecialInfoFormatter(HeatingCoilSpecialValueFormatter.INSTANCE)` shows heat like the EBF page.
- NEI layout: `LargeNEIFrontend`, `maxIO(15, 15, 15, 15)` (3 x 5 slots per block), `logo(MTRecipeMaps.MT_LOGO)`,
  `setShiftY(8).setHeight(240)` - LCR / Plasma Forge family: item inputs top left, fluid inputs *below*
  (y = 8 + item rows * 18), outputs top right with fluids below; 5 + 5 rows -> 170x190 (items y = 8..80, fluids
  y = 98..170), text below, handler ~240. `MT_LOGO` = GregTech/ModularUI flavour of the MessTech logo
  (`UITexture.fullImage("messtech", "gui/picture/mt_logo")`), reused by `OneStepCircuitPoolFrontend`;
  `LargeNEIFrontend` overrides only the logo *position* (80, 62). Not the default frontend:
  `UIHelper.getFluidInputPositions` pins fluid slots to row y=62, `UIHelper.getItemInputPositions` grows the item grid
  down from y=6, so a big `maxIO` (the old `18, 18, 12, 12`) overlaps them; `maxIO` is display-only ("does not
  actually restrict the number of items that can be used in recipes") but sizes that phantom grid - raise it when a
  recipe outgrows it.
- Recipe classes: `com.MessTech.common.recipe.MTChemicalTwisterRecipes` (`addChemicalTwisterRecipes()`, once from
  `GTRecipes.loadRecipes()` at FMLLoadComplete) + `loadRecipePostInit()` (once from `CommonProxy.postInit()`) for recipes
  waiting on other mods (the H2O2 one). Builders grab `RecipeMap<RecipeMapBackend> MT = MTRecipeMaps.MTChemicalTwisterRecipes;`
  and end with `.addTo(MT)`. Audit: one call site (no double registration), all builders on
  `MT`, duration/EU/t/heat/structure-level on every recipe, no >64 stack clamped by the stack factories, no >64 stack in
  a plain `itemInputs`, every recipe fits the NEI grid, no shared input signature.
- One-step platinum-group-metal recipe (first builder): 45 `WerkstoffLoader.PTMetallicPowder` +
  NaOH/saltpeter/zinc/calcium + 81 potassium disulfate dust (the chain burns 11579 mB molten; 1 dust == 144 mB, so dust
  keeps the fluid list short) + ammonia/HCl/HNO3/CO/salt water -> 32 Pt, 21 Pd, 10 Ir, 24 Ru, 7 Rh, 1 Os **plus the
  whole net byproduct list of the line** (every species nothing consumes again): 162288 mB chlorine, 144737 mB NO2,
  51265 mB water, 30000 mB calcium chloride (fluid), 10338 mB ethylene, 3333 mB steam, 2105 mB molten potassium, and 172
  sodium nitrate / 69 zinc sulfate / 48 calcium chloride / 22 salt / 10 + 10 PGS residue dust. `RECIPE_IV` (7680 EU/t) /
  256 s / heat 2701 K / level 1 (`.metadata(MTRecipeMaps.CHEMICAL_TWISTER_STRUCTURE_LEVEL, 1)`). Werkstoff ingredients
  need `Werkstoff#get`; `GTOreDictUnificator.get(prefix, werkstoff, amount)` resolves the ore dict by
  `Werkstoff#toString` (not overridden) -> silently `null`.
- Stack sizes above 64: `GTUtility.copyAmountUnsafe(amount, stack)` (`copyAmount`/`Materials#getDust` clamp to 64)
  **and `itemInputsUnsafe(...)`** - plain `itemInputs(ItemStack...)` re-copies through `GTUtility.copyAmount`
  (`fixItemArray(inputs, false)` -> `GTOreDictUnificator.setStackArray(.., false, ..)`), silently clamping 124 to 64.
  Outputs stay as stored (`itemOutputs`), so 172/69 survive. `GTRecipe#buildItemInputCache` merges duplicate inputs of a
  type by summing: the old "two 62 stacks" form matched identically, but NEI draws one slot per input entry; one unsafe
  stack keeps an ingredient on one NEI slot (NaOH 124, K2S2O7 81, sodium nitrate 172, zinc sulfate 69).
- That recipe is the *net* stoichiometry of the whole GT5U platinum line (`bartworks` `PlatinumSludgeRecipes`), not a
  guess: each recipe as a stoichiometric vector, cyclic intermediates balanced exactly, everything produced but never
  eaten again dropped, free directions fixed by requiring a physically realisable steady state (no negative recipe
  runs), cross-checked against the Java recipe, pool registration and heat semantics. Platinum Metallic Powder is the
  only metal feed - the Pt line's "palladium enriched ammonia" byproduct carries the palladium, so no Palladium Metallic
  Powder (palladium ore). The Pd line's circuit-2 recipe (`PDAmmonia` -> `PDSalt`) is excluded on purpose: a palladium
  printer (ammonia in, palladium out) would make the ratio meaningless. Sifter yields at expected value (0.95), amounts
  rounded from the exact ratio (worst case 6 %, rhodium 6.6 -> 7), sodium hydroxide as two 62 dust stacks because
  `Materials#getDust` caps a stack at 64.
- Heat: 2701 K asked for and IV energy reaches 3001 K, so Kanthal is the minimum coil; cupronickel at IV reaches only
  2101 K and is refused. The IV EU/t needs an IV energy hatch (the search only returns payable recipes).

### MTHugeChemicalReactor (巨型化学反应釜)

- First machine on the module base: the **Large Chemical Reactor's pool** (`RecipeMaps.chemicalReactorRecipes`) with
  **perfect overclock** (`isEnablePerfectOverclock()` -> `true`, so `MTMultiMachineBase#createProcessingLogic` calls
  `setOverclock(4, 4)`: EU/t x4, duration /4, total energy untouched).
- No bonus of its own: the `getBase*` hooks of `MTModuleMultiMachineBase` stay 1, so `getSpeedBonus()`,
  `getEuModifier()` and `getMaxParallelRecipes()` are exactly what the modules supply (speed and EU multiply, the
  parallel module replaces). One parallel control module at most (`addModule`), any number of speed/EU modules.
- Module slot = element `'B'`: its `HatchElementBuilder.atLeast(...)` list ends with `MTModuleHatchElement.Module`,
  adder `MTModuleMultiMachineBase#addModuleHatchToMachineList` - the scan links the hatch and refuses a module the
  machine does not take (or a second parallel one).
- `checkMachineStructure` (base hook - `checkMachine` is final) forgets the coil level, then checks the piece plus
  `checkHasAnyInput/Output/Energy`; the base clears the module list first, so coil and modules belong to the current
  structure.
- Coil band (element `'A'`) =
  `GTStructureChannels.HEATING_COIL.use(activeCoils(ofCoil(this::setCoilLevel, this::getCoilLevel)))`: any tier taken,
  level in `mCoilLevel` (`getCoilLevel()`) and published as the coil sub channel that gives the hologram preview and
  BlockRenderer6343 their coil slider. No pool recipe asks for the level - structure requirement, not a heat source.
- Tooltip: house style, one `addInfo(translate(key))` per line, text/colours in the lang files
  (`machine.hugechemicalreactor.machinetype`, `machine.hugechemicalreactor.tooltip.*`: 配方 / 模块 / 结构 groups plus
  the `details` pair). The written 5x5x5: chemically inert machine casing shell with the hatches, a cross of PTFE pipe
  casing in the chamber middle, 8 heating coils on the face opposite the controller.
- Face: the Large Chemical Reactor's (idle + running, each with glow layer,
  `Textures.BlockIcons#createTextureWithCasing` + `ICasingTextureProvider#getCasingTexture` =
  `Casings.ChemicallyInertMachineCasing.getCasingTexture()`) - the Chemical Twister's level 1 face.
- Assembler (`RecipeMaps.assemblerRecipes`, in `GTRecipes#loadRecipes`, right after the Chemical Twister): 64
  `Machine_Multi_LargeChemicalReactor`, 4 `Machine_IV_ChemicalReactor`, 4 `Casing_Pipe_Polytetrafluoroethylene`, 8
  `Casing_Coil_Cupronickel` (the level 1 coil), 16 IV circuits
  (`new Object[] { OrePrefixes.circuit.get(Materials.IV), 16 }`, GT5U's own form), 18432 L molten PTFE
  (`Materials.Polytetrafluoroethylene.getMolten(144 * 128)`), integrated circuit 17, `eut(RECIPE_IV)`,
  `duration(MINUTES * 2)` -> one Huge Chemical Reactor. PTFE pipes and coils are the two ingredients its own structure
  is built from.
- Registered as `MTItemList.MTHugeChemicalReactor` by `MTMachineLoader` under `MT_ID + 34`, lang key
  `machine.hugechemicalreactor.name`. Brand line names no author:
  `AuthorDynamic.registerAddon(AuthorDynamic.MODULE_PROJECT, () -> translateToLocal("messtech.moduleProject"), ...)`
  prints `添加模组: ModularProject` with the word wearing the modular animation, see `MTModuleProjectText`.

### MTComprehensiveMiningPlant (综合采掘工厂)

- Ported from Elinar's standalone verification mod (`tmp/ElinarInfMiner/`), then given the **real structure** that mod
  shipped with 1×1×1 placeholder: 11 wide × 10 high × 10 deep, controller at `5, 7, 4` (front face, 8th layer up,
  centred). Shape string is the in-game Structure Writer's **transposed scan** (`[y][z]` layers of rows, chars along x),
  so `addShape(MAIN, transpose(structure_string))` and `checkPiece/buildPiece(MAIN, 5, 7, 4, ...)`; `construct` /
  `survivalConstruct` use the same offsets (`survivalBuildPiece(..., skipPlaceHints = false, skipSolidBlocks = true)`).
  Elements: A = `Casings.SteelGearBoxCasing`, B = `ofFrame(Materials.Steel)`, C = `ofFrame(Materials.Tritanium)`, D =
  `ofBlock(GregTechAPI.sBlockMetal9, 5)` (奥利哈钢块 / Oriharukon Block - it replaced the recipe-less HSLA Steel Block),
  E = `ofBlock(GregTechAPI.sBlockMetal6, 13)` (Steel Block),
  G = `Casings.ReboltedNaquadahCasing` (the scan's "special tile" `BWTileEntityMetaGeneratedBlocksCasingAdvanced` - the
  scanner prints every tile entity as a class, so the scan could not say the meta; the chosen casing is the fixed one),
  F = `HatchElementBuilder.atLeast(OutputBus, OutputHatch).casingIndex(Casings.HighPowerCasing.getTextureId())
  .hint(1).buildAndChain(Casings.HighPowerCasing.asElement())` - the hatch region. `atLeast` is only the preview filter,
  so `checkMachine` enforces the real requirement itself: `mOutputBusses` and `mOutputHatches` must both be non-empty
  (`StructureErrors.of("machine.comprehensiveminingplant.structure.error.no_output_(bus|hatch)")`, shown by
  `createStructureErrorWidget` in the GUI terminal). No energy/maintenance hatch: `getDefaultHasMaintenanceChecks()` /
  `shouldCheckMaintenance()` are `false` and `checkMaintenance()` is a no-op - but `doRandomMaintenanceDamage()` **must
  return `true`** (the source mod returned `false`, and GT's `runMachine` guard
  `mMaxProgresstime > 0 && doRandomMaintenanceDamage()` then skipped the whole recipe tick, freezing the cycle; same rule
  as `MTMultiMachineBase`).
- **Hatch casing index must stay below 16384**: the controller's `getCasingTexture()` and F's `casingIndex` both use
  `Casings.HighPowerCasing` (TecTech `gt.blockcasingsTT:0`, casing texture page 8 → id 1024, zh name 高能机械方块).
  A BartWorks advanced casing id such as `Casings.ReboltedNaquadahCasing.getTextureId()` = 32090 **crashes the hatch
  renderer**: `MTEHatch#updateTexture` splits the id as `texturePage = id >> 7` without masking and `MTEHatch#getCasingTexture`
  then indexes `casingTexturePages[250]` while the table only has 128 pages (`ArrayIndexOutOfBoundsException: Index 250 out
  of bounds for length 128`, hit from the NEI multiblock preview through Angelica's ISBRH pass). G is therefore only a
  structure block, never a hatch background. The casing page math: `Textures.BlockIcons.casingTexturePages[128][128]`,
  valid ids `0..16383`, `getCasingTextureForId` masks but `MTEHatch` does not.
- The tooltip intentionally has **no hand-written structure description** (the "结构：" block was removed); the standard
  `beginStructureBlock / addController / addCasing / addOutputBus / addOutputHatch` section is kept for the NEI
  structure info and hint dots.
- Real work is in the GT recipe cycle (`checkProcessing`, one cycle = one second), the rest in `onPostTick`:
  - ores: `VoidMinerUtility.dropMapsByDimName` (+ `extraDropsByDimName`, merged via `isDistributionCached`) of the
    dimension, `ORE_PER_SECOND_PER_PARALLEL = 64` ores/s per ore parallel. The roll is skipped while the map's
    `getTotalWeight() <= 0`: `DropMap#nextOre` dereferences an `ores` array that is only built by
    `isDistributionCached`, so the source mod's unconditional roll could NPE on a void-mineable dimension without
    entries;
  - fluids: `GTMod.proxy.mUndergroundOil.GetDimension(dim)` underground oil field, rate =
    `GTUOFluid#getRandomAmount(Random(name.hashCode())) * fluidParallel / UndergroundOil.DIVIDER` (5000) mB/s;
  - power: no energy hatch - `WirelessNetworkManager.addEUToGlobalEnergyMap(owner, -n)` in bulk, `EU_PER_PARALLEL =
    32768` EU/t per parallel, buffer = 2 minutes of the current draw refilled every `REFILL_INTERVAL = 1200` ticks; a
    failed scheduled refill disables working. On restart or NBT reload, `onWorkStart` keeps the prepaid balance
    and buys only the shortfall to two minutes, falling back to a one-second target. Reducing parallel lowers the
    target without discarding a surplus. A failed startup leaves the balance untouched.
  - output: **standard GT output** - `checkProcessing` rolls the second into `mOutputItems` / `mOutputFluids` and GT
    ejects them into the F-region output buses and output hatches. The AE proxy, the `poweredInsert` buffers and the
    channel requirement of the source mod are gone (an ME output bus does that job now);
  - chunk: implements GT's `IChunkLoader` (`getActiveChunk`) and forces it through `GTChunkManager`.
- `checkProcessing` starts with `if (!wasWorking) prepareWorkData()`: the first recipe check can arrive in `onPostTick`
  before `onWorkStart` ran, so parallels/maps would otherwise be stale for the first second. `prepareWorkData` applies
  `configuredOre` / `configuredFluid` and re-reads the dimension data; `onWorkStart` additionally fills the EU buffer and
  loads the chunk.
- Parallel settings are GUI-only and take effect on the next start (`configuredOre` / `configuredFluid`); the GUI is
  `MTComprehensiveMiningPlantGui` (extends `MTMultiMachineBaseGui`, so the MT logo stays) whose terminal text is
  replaced - and ends with `createStructureErrorWidget`, so a missing output bus/hatch is visible - and whose button
  column has the power switch, the structure update button (the tower supports construct/survival build), the
  screwdriver button opening the parallel sub panel and the **controller special slot**. `shouldDisplayVoidExcess/
  InputSeparation/BatchMode/RecipeLock` are `false` (no recipe map).
- **Dimension marker override (维度标记)**: an EOH dimension marker (`gtneioreplugin`'s `ItemDimensionDisplay`, the block
  item EOH uses to pick its planet recipe) in the controller's **special slot** (`mInventory[1]` via
  `getControllerSlot()`) overrides the dimension the machine mines - both the ore table and the underground oil field.
  `readDimensionMarker` maps the marker's abbreviation through `DimensionHelper.ABBR_TO_INTERNAL`; `computeDropMap` then
  uses that GalacticGreg name instead of `DimensionDef#getDefForWorld` (a marker for a dimension without an ore table
  simply yields no ores), and `computeFluids` resolves the target's `GTUODimension` without loading its world:
  `GalaxyRegistry`'s celestial body registry gives the dimension id (`CelestialBody#getDimensionID`, the body names are
  exactly the GalacticGreg names), then GT's own id / provider-class-fragment / `Default` rules apply, blacklisted ids
  included. The marker is never consumed; `onPostTick` -> `refreshDimensionOverride` re-resolves whenever it is inserted,
  swapped or removed (also while the machine is idle) and the first tick after a reload resolves once
  (`dimensionInitialised`). The GUI terminal shows `维度覆盖：<维度名>` from `getMiningDimensionName()` - the raw
  GalacticGreg name is localized client side via `DimensionHelper#getDimUnlocalizedName` (`gtnop.world.<name>`), never
  the dimension id - and the machine tooltip only gained the single line
  `machine.comprehensiveminingplant.tooltip.details.override` (`§7· 可使用维度标记覆盖机器勘探维度`).
- **Localization rule for this machine** (it has no recipe map, so all its text is its own): the sync values, WAILA NBT
  and `MTMiningPlantRegistry` only carry raw numbers and fluid registry names; every visible string is formatted client
  side from `machine.comprehensiveminingplant.*` keys in both lang files. `getInfoData()` is the exception (GT calls it
  server side, like every other machine here). The structure part names in the tooltip come from
  `Casings#getLocalizedName` / GT item display names, so they follow the pack's own localisation.
- Registered as `MTItemList.MTComprehensiveMiningPlant` by `MTMachineLoader` under `MT_ID + 79`, lang key
  `machine.comprehensiveminingplant.name`. Author line is **hardcoded**:
  `AuthorDynamic.registerElinarAuthor(...)` prints `messTech.addByAuthor` (`添加者:` / `Added by:`) + one space +
  `AuthorDynamic.Author_Elinar = "§[pf]乳胶芷若喵§r"` (the `§[pf]` marker is the petalfall text effect, closed by `§r`)
  and adds **no** `添加模组: MessTech` line. `messTech.addByAuthor` lives next to `messTech.addBy` in both lang files.
- Assembler recipe in `GTRecipes#addComprehensiveMiningPlantRecipe`: LuV hull, 64 Steel frames, 32 Tritanium frames, 4
  Steel Blocks, 8 Rebolted Naquadah Casings, 16 High Power Casings, 8 `ItemList.OilDrill4` and
  `bartworks.common.loaders.ItemRegistry.voidminer[0]` (Void Miner I) as the functional core, 16 UV circuits; 2304 L
  molten PTFE, circuit 6, `eut(RECIPE_ZPM)`, 325 seconds. Casing stacks are built with the local `casingStack(Casing,
  amount)` helper: GT's `ICasing#toStack(int)` **ignores its amount argument** in 5.09.54.205 (always returns a stack of
  one), so `.toStack(8)` would silently make the recipe need a single casing - note that several older recipes in
  `GTRecipes` still use `.toStack(N)` and therefore under-count the same way. The source mod scanned
  `GregTechAPI.METATILEENTITIES` for the Void Miner class name; the BartWorks list is the direct reference.
- `/messtech infiore` lists the loaded machines: `MTMiningPlantRegistry` is a static, save-local `LinkedHashMap` keyed
  `dimension:x:y:z`, filled on `onFirstTick`, dropped on `onRemoval` and **cleared on server stop**
  (`CommonProxy#serverStopped`, wired in `MessTech#serverStopped`; the source mod leaked entries across worlds). The
  command sends a `ChatComponentTranslation` (`command.messtech.infiore.entry`), so the output is localized client side.

### MTComputingCenter
- 3 modes, screwdriver switches, blocked while active or heat present.
- Mode 0: racks produce computation; energy = 1A UEV + 1A UEV per 100,000 computation (ceil).
- `checkProcessing` starts all three modes at full efficiency. `loadNBTData` also restores full efficiency for
  active cycles from older saves, so GT's idle efficiency decay cannot inflate the draw of the first job.
- Modes 1 and 2 use the Nano Research Holder (`MTResearchHolder`, 32496) at F. Upgrade a TecTech Object Holder
  with one redstone comparator in a shapeless craft. The original slot, status indicator and player inventory use
  `MTEHatchObjectHolderGui`. The ghost slot on the right accepts an NEI product and stores one marker independently
  of the real input. Left-click it with an empty hand to clear.
- Mode 1 uses the real holder input and a data stick. For a shared research input, `ResearchRecipeSelector`
  prefers the marked output with matching NBT, then matching item and metadata, then the first eligible recipe.
  Selection is snapshotted at job start. Changing the marker affects the next job. Inputs are consumed on completion.
  The marker is ignored by scanner mode and is never a real inventory slot.
- Mode 2: scanner; same research-style logic; `RecipeMaps.scannerHandlers.findRecipe(...)`;
  required computation = `researchTime * 2^(tier-1)`, `eRequiredData = 1`,
  EU = `max(|eut|, TierEU.RECIPE_UV)`.
- Wireless computation output via `WirelessComputationPacket.uploadData(...)` with real world tick.
- Waila mode uses string mode tag.

### BosesCraftingArray save compatibility

When an active older job has missing, empty or invalid `becNaniteTiers`, defer its reconstruction until the BEC
recipe map has been populated by `CommonProxy.serverStarted`. No power is charged and no progress is made while
waiting. Saving again during this window keeps the tiers absent so the next load still performs the migration.

### MTAssFactory
- Extends `MTMultiMachineBase` (not wireless).
- Mode 0 = Component Assembly Line: generic `ProcessingLogic` recipe map lookup; recipe casing tier (`mSpecialValue`)
  capped by `MTMultiMachineBase#getEnergyHatchTier()` (highest energy hatch tier, exotic hatches included) - so
  laser/multi-amp hatches count, the best hatch sets the limit, and that tier also drives the Tier 1 parallel count.
- Mode 1 = Assembly Line: data-stick / Data Access, LevelTier 2, unordered input matching by `MTAssemblyLineMatcher`
  instead of a recipe map lookup (not the original ordered AL), no single-recipe locking
  (`supportsSingleRecipeLocking()` false, like GT's own Assembly Line).
- Structure `F` accepts the Data Access hatch.
- `MTRecipeMaps.assFactoryAssemblyLineRecipes` = independent Assembly Line map holding **only fake NEI pages**, one per
  `RecipeAssemblyLine` definition (alternatives kept, NEI cycles them in one slot), no runnable recipes on purpose - see
  `docs/GT5U-NOTES.md` § 11.6.
- `MTAssemblyLineMatcher` resolves an authorised definition per recipe check against the input buses: each bus one
  unordered pool (wildcard-damage alias in, NBT ignored), each slot taking the alternative leaving the most parallels -
  ingredients may sit in any bus in any order, "A or B" satisfied by whichever is there. That list then runs the normal
  `ProcessingLogic` pipeline: parallels, perfect overclock, void protection, debug/ME buses and consumption stay shared
  code.
- Assembly Line **recipe conflict solver** (`MTAssemblyLineConflictSolver`, run from
  `MTRecipeMaps#populateAssFactoryAssemblyLineRecipes` before the NEI pages are built). The unordered pool makes a
  definition whose ingredients are contained in another one's input list match while the player loaded the bigger
  recipe: with `{D,A,B,C}`, `{A,B,C}` and `{E,B,A,C}` registered, loading the first recipe's materials also satisfies
  `{A,B,C}`, and the matcher's cheap-EU/t-first order let it run and leave `D` behind ("串配方"). The solver simulates
  each definition as a loaded pool - item amounts as the definition asks, one variant per alternative choice and per
  single-slot substitution (`mOreDictAlt`), fluids included - and asks `MTAssemblyLineMatcher#materialise` which other
  definitions the pool also satisfies. Every definition on either side of a conflict pair is marked, connected groups
  get GT programming circuits `1..24` (`ItemIntegratedCircuit#MAX_CIRCUIT_NUMBER`; smallest groups first, registration
  order inside a group, so the assignment is deterministic and identical on client and server); groups that no longer
  fit 24 stay without a circuit.
- A conflicted definition only matches while the machine offers its number as a **programming circuit selector**.
  `MTAssemblyLineCircuitSelectors` collects them from all three places GT5U keeps a configured circuit, always the
  zero-sized integrated circuit (`stackSize == 0`, `GTUtility.isAnyIntegratedCircuit`); a physical circuit stack is a
  recipe ingredient and stays ignored:
  - an ordinary input bus' ghost circuit slot (the ME/compressed buses expose it through `getStackInSlot` inside the
    recipe-processing window; the scan walks the highest slots first, one number per bus);
  - a dual input hatch's own circuit slot (`IConfigurationCircuitSupport`; e.g. the Crafting Input Buffer's ghost
    circuit). `MTEMultiBlockBase#doCheckRecipe` routes such hatches into `mDualInputHatches`, **not** `mInputBusses`;
  - zero-sized integrated circuits among the recipe check's current input items: GT5U adds an `IDualInputHatch`'s
    shared items - its circuit slot included - to that array (`doCheckRecipe`, and the pattern cache through
    `getPatternInputs`), which is also how a Crafting Input Buffer machine's circuit reaches the matcher.
    (Issue #12: the first version scanned only `mInputBusses`, so every conflict-gated recipe silently matched nothing
    on a CRIB-fed machine - `MTAssemblyLineProbe` shows bus-only selectors 0/24 vs item-based 24/24.)
  `MTAssemblyLineMatcher#materialise` also appends `GTUtility.getIntegratedCircuit(N)` - stack size 0, the same
  "present but never consumed" convention as `GTRecipeBuilder#circuit` - so the materialised recipe carries its
  selector. Candidates sort by required item count (most first) then EU/t: for the groups without a circuit number the
  bigger recipe keeps the run, and for unambiguous matches only one candidate can match anyway.
- `MTAssemblyLineProbe` (dev regression probe, no effect unless enabled): put a `messtech-probe.enabled` file into the
  server working directory and start the dev server
  (`./gradlew runServer -PrunServerWorkingDirectory=run/probe-server --no-configuration-cache`); at
  `FMLServerStartedEvent` it re-runs the Assembly Line pool and checks, logging `[ALProbe]` lines and shutting the
  server down afterwards: every conflict-gated recipe fed through a simulated Crafting Input Buffer input array (with
  and without the input-item selector source), every alternative variant of the Wetware Mainframe definition, and
  self-materialisation + parallel acceptance of all definitions. The 8 definitions it reports as unmatchable have null
  ingredients registered by addons (broken recipes, unmatchable in GT's own Assembly Line too).
- NEI pages show the assignment with `MTRecipeMaps#ASS_FACTORY_CONFLICT_CIRCUIT`, a `RecipeMetadataKey` drawn in the
  description area (like the Chemical Twister's structure level): two lines,
  `mt.recipe.assfactory.circuit_conflict.line1/line2`, "检测到冲突: 分配电路板 N 来制作该配方." The pool height is 130
  so three generic description lines plus those two fit. The solver logs definition count, conflicting recipes, group
  count, circuit count and elapsed time; groups skipped by the 24 limit and truncated supply-variant scans are warned
  about.
- Front texture: Advanced Molecular Casing base + Quantum Force Transformer face overlay; tooltips mention modes, data
  access, energy tier limit.

### MTInventoryInputBusME / MTInventoryInputHatchME
- ME hatches `32407` (item bus) / `32408` (fluid hatch); extend the GT5U advanced stocking ME bus/hatch classes ->
  advanced GUI with auto-pull toggle (only the first 16 entries shown).
- Auto-pull: every `startRecipeProcessing()` snapshots the whole AE storage, exposing every distinct ME item/fluid type
  above the configured minimum stock size/amount for one recipe check - the original stocking hatch's per-recipe-check
  pull, so machines feed continuously.
- `autoPullRefreshTime` still governs the parent GUI's first-16 auto-refresh, not the full snapshot.
- Manual mode: normal GT5U stocking bus, only the manually configured 16 slots, no full-network pull.
- `endRecipeProcessing` extracts only the consumed difference from AE; registered in `MTMachineLoader` and
  `MTItemList`.

### MTWirelessVacuumConveyorInput / MTWirelessVacuumConveyorOutput
- Registered as `32409` (input) / `32410` (output); extend the normal GT5U VCI/VCO classes, so existing NAC module
  structure code accepts them. They are built from GT5U's vacuum hatch GUI (`MTEHatchVacuumConveyorGui`, re-wrapped by
  `MTWirelessVacuumConveyorGui` below); the frequency/private GUI of the first implementation is gone.
- Pairing is **data stick address pairing**, adapted from GT-Not-Leisure's `WirelessVacuumConveyor*Hatch`
  (`tmp/GT-Not-Leisure/src/main/java/com/science/gtnl/common/machine/hatch/`): left-click the output hatch with a
  data stick -> the stick stores `{type, dim, x, y, z}` (`type = messtechWirelessVacuumConveyorOutput`) plus a
  display name; right-click an input hatch with that stick -> both hatches store each other's address
  (`wirelessVacuumLink` NBT on each side, dimension included) and the link is ready. Rebinding detaches the old
  partners first; an unloaded or foreign old partner is left to self-heal (`isDeadLink`). Binding loads the target
  chunk once (`GTUtil.getTileEntity(..., true)`) so a far-away output can be paired from an input on the other side of
  the map; the move tick itself never loads chunks.
- **Strict 1:1**: the output keeps one input address and the input keeps one output address. The transfer is push-only
  from the output - a single mover at `tick % 20 == VACUUM_MOVE_TICK` (= 17) - and only while both reverse references
  match, so the old pull+push double path (two outputs merging into one input, two inputs racing for one output)
  cannot happen. A missing/wrong-type/re-pointed counterpart is dropped by the tick; a colour mismatch only pauses the
  link.
- **Same colour is mandatory** and unpainted never links: the dye is still the NAC module routing channel, so it is
  checked at bind time and re-checked on every move tick - repainting one end pauses the link until both match again.
- Cross-container: works across NACs and dimensions while both chunks are loaded (`DimensionManager.getWorld` +
  `blockExists`, never force-loaded); an unloaded counterpart reports `chunk_unloaded` / `dim_unloaded` and the packet
  stays in the output hatch.
- Both hatches: `canConnectOnSide()` false, `getNeighbours()` empty and removed from `VacuumFactoryGrid` on first
  tick / colour / facing change, so they never join a wired vacuum network. `@IMetaTileEntity.SkipGenerateDescription`
  on both classes - GT checks the **concrete** class (`ItemMachines#isSkipGenerateDescription`), so it has to be
  repeated on our subclasses - and `getDescription()` is rebuilt by `WirelessVacuumConveyorUtil#decorateDescription`.
  `getInfoData()` appends one live link-state line from `WirelessVacuumConveyorUtil#appendLinkInfo` (unpaired / linked
  with dim+coords / dim or chunk unloaded / target missing / wrong hatch type / colour mismatch / stale link, plus the
  expected counterpart address when not cleanly linked), encoded with `IGregTechDeviceInformation.encode` so the client
  translates it.
- **GUI** (`com.MessTech.common.machine.hatch.MTWirelessVacuumConveyorGui`, returned by both hatches' `buildUI`):
  GT5U's vacuum conveyor content (4x4 circuit-component grid, storage-cell drain row, void button) plus a one-row link
  bar in the strip under the grid (`bottomRel(0).leftRel(0)`): an 8x8 colour dot (green linked / red unbound / yellow
  broken - AE2's wireless status indicator idea), the state text (`machine.wirelessvacuum.gui.state.*`) and an 18x18
  `GTGuiTextures.OVERLAY_BUTTON_HIGHLIGHT_BLOCK` button. The panel is 198x203, the native size of the nanochip theme's
  `BACKGROUND_NANOCHIP` texture, which leaves the bar an 18-px strip instead of overlapping GT's widgets; the stored peer
  address is not inline (it does not fit next to the state text in both languages) but the second line of the button's
  tooltip (`gui.target` / `gui.target.none`). Left click on the button closes the screen and outlines the peer hatch in
  the world; while nothing is paired the button is inert (an MUI2 disabled widget is not rendered at all) and its tooltip
  says why.
- The link state and peer address are server-side only, so the GUI gets them through MUI2 sync values (`linkState` /
  `linkHasTarget` / `linkTargetDim|X|Y|Z`, `IntSyncValue`/`BooleanSyncValue` getters that `detectAndSendChanges` re-reads
  every tick). The getters are side-safe - `WirelessVacuumConveyorUtil#linkState` returns `UNBOUND` on the client, the
  address getters 0 - so no server-only world lookup ever runs client-side.
- **Highlight mechanism** (`com.MessTech.common.render.highlight`, ported from AE2's
  `appeng.client.render.highlighter`): `IHighlighter` (noWork / renderHighlightedBlocks / clear / getExpireTime) +
  `HighlighterManager` (one `RenderWorldLastEvent` handler with AE2's 500 ms wall-clock blink phase and expiry check;
  `init()` registered from the client proxy) + `BlockPosHighlighter` (static `highlight(player, dimension, x, y, z)`; red
  1x1x1 outline drawn through walls; AE2's duration `clamp(500 ms * taxicab distance, 3 s, 30 s)`; a block in another
  dimension is not drawn and is reported in chat instead). No packet is involved - the GUI already holds the synced
  coordinates, and the render hook keeps the outline alive after the screen closes.
- **Waila**: both hatches override `getWailaNBTData` (server: `WirelessVacuumConveyorUtil#writeWailaData` writes the live
  `LinkState` and the peer address into the Waila tag) and `getWailaBody` (client: `appendWailaBody` decodes and
  translates it), AE2 wireless-connector wording: `machine.wirelessvacuum.waila.linked` ("已连接: dim/coords", green),
  `waila.unbound` ("未连接", red), plus `waila.unloaded` / `waila.invalid` for the unloaded and broken states. The
  `getInfoData` scanner lines above are unchanged.
- Unbind: sneak + wire cutter right-click on either hatch (`onWireCutterRightClick`). The own side is always cleared,
  the counterpart only when the player may configure it.
- Permissions: binding/unbinding re-points the *output* hatch, so `canConfigure` requires the player to be its owner or
  an operator (`player.canCommandSenderUseCommand(2, ...)`).
- Legacy: the first implementation stored `wirelessFreq` / `wirelessOwner`; `loadNBTData` reads its own address and then
  drops both old keys, so an old world's wireless hatches start unpaired and are re-paired with a data stick.
- Crafting is unchanged: one assembler recipe per hatch on its wired counterpart (`ItemList.Hatch_VacuumConveyor_Input`
  / `_Output`), UIV.

### MTWirelessBeamlineInput / MTWirelessBeamlineOutput / MTWirelessBeamlineAdvancedOutput
- Registered as `32470` (input), `32471` (output), `32472` (filtered output); extend GT5U's
  `MTEHatchInputBeamline` / `MTEHatchOutputBeamline` / `MTEHatchAdvancedOutputBeamline`, so every beam machine (LHC,
  beam splitter, beam crafter, target chamber, LINAC, source chamber, synchrotron, beam mirror, beam stabilizer) accepts
  them unchanged - the structure adders and `BeamHatchElement` only test `instanceof` / `mteClasses()`. Caveat: machines
  building slots with `buildBeamline*Hatch(...)`/`hatchId(...)` (LHC, beam splitter, beam crafter, LINAC, beam mirror,
  stabilizer) filter the *hologram* by MTE id, so a correctly placed wireless hatch is flagged by the "show errors"
  channel and autoplace can only pull the wired hatch; the structure still validates and the machine runs - place them
  by hand.
- Pairing is **data-stick address pairing**, the same contract and flow as the wireless vacuum conveyor
  (`WirelessVacuumConveyorUtil`): left-click the output hatch (plain or filtered) with a GT data stick -> the stick
  stores `{type, dim, x, y, z}` (`type = messtechWirelessBeamlineOutput`) plus a display name; right-click the input
  hatch with that stick -> both hatches store each other's address (`wirelessBeamlineLink` NBT on each side, dimension
  included). Rebinding detaches the old partners first; an unloaded or foreign old partner is left to self-heal
  (`isDeadLink`). Binding loads the target chunk once (`GTUtil.getTileEntity(..., true)`) so a far-away output can be
  paired from an input on the other side of the map; the move tick itself never loads chunks. Sneak + wire cutter
  right-click on either hatch unbinds.
- **No colour rule**, the one deliberate difference from the wireless vacuum conveyor: there the dye is the NAC module
  routing channel, here the hatches have no such channel, so painting is ignored and unpainted hatches pair like any
  other. `WirelessBeamlineUtil.LinkState` therefore has no `COLOR_MISMATCH`; the rest of the state set matches.
- **Strict 1:1**: the output keeps one input address and the input keeps one output address, and the transfer is
  push-only from the output - the single mover on GT5U's own beamline hook (`MTEHatchBeamlineConnector#onPostTick` calls
  `moveAround`, i.e. `WirelessBeamlineUtil#moveBeam`, at `MOVE_AT` = `tick % 20 == 4`) - and only while both reverse
  references match, so two outputs cannot merge into one input and two inputs cannot race for one output. Nothing is
  transmitted while unpaired. A missing/wrong-type/re-pointed counterpart is dropped by the 20-tick check; an unloaded
  counterpart keeps the address and only pauses the link, reporting `chunk_unloaded` / `dim_unloaded`.
- `moveBeam()` replaces the wired hatch's pipe walk and never queues: the packet is offered once per move tick and
  belongs to the tick it was published in, like the wired hatch with no pipe reaching an input.
- `canConnect()` false on both sides, so beamline pipes neither connect to nor render a connection for them. The wired
  output hatch ignores `canConnect` when walking its line of sight, so the wireless input also overrides `setContents()`
  and only accepts the packet its own `WirelessBeamlineUtil.moveBeam()` is handing over: a wired hatch parked in front
  cannot bypass the explicit pair.
- The input keeps GT's inherited expiry logic: a beam not refreshed within one move tick is dropped, so re-pointing a
  hatch or breaking the pair stops the machine instead of caching a stale particle stream.
- The filtered variant inherits the LHC/beam splitter particle blacklist: the machine writes `acceptedInputMap` and
  `dataPacket`, GT5U's ModularUI edits the map - only the transport changed. Its right-click still opens that GUI; the
  address is saved with a left-click, like the plain output.
- Scanner info (`getInfoData()`) mirrors the wireless vacuum conveyor and stays inside the eight lines documented by
  `IGregTechDeviceInformation` (the parent reports at most six): one live link-state line (unpaired / linked with
  dim+coords / dim or chunk unloaded / target missing / wrong hatch type / stale link) plus the expected counterpart
  address when not cleanly linked, emitted through `IGregTechDeviceInformation.encode(...)` - or as a bare lang key - so
  the client translates them; the state stays server-side.
- **WAILA**: all three hatches override `getWailaNBTData` (server: `WirelessBeamlineUtil#writeWailaData` writes the live
  `LinkState` and the peer address into the WAILA tag) and `getWailaBody` (client: `appendWailaBody` decodes and
  translates it), with the wireless vacuum conveyor's AE2 wireless-connector wording:
  `machine.wirelessbeamline.waila.linked` (connected + dim/coords, green), `waila.unbound` ("未连接", red), plus
  `waila.unloaded` / `waila.invalid` for the unloaded and broken states.
- Legacy: the first implementation paired by dye colour and stored nothing, so an old world's wireless beamline hatches
  simply start unpaired after the update - nothing to migrate.
- Lang in `machine.wirelessbeamline.*`. The hatches carry `@IMetaTileEntity.SkipGenerateDescription` because their
  description goes straight to the tooltip: without it GT5U dumps one instance's description into `GregTech.lang` at
  client setup. GT5U checks the **concrete** class (`ItemMachines#isSkipGenerateDescription`), so the annotation cannot
  be inherited - the wireless vacuum conveyor hatches carry it on their own classes for the same reason.
- Crafting: one assembler recipe per hatch in `GTRecipes.loadRecipes()`, each on its wired counterpart
  (`LanthItemList.LUV_BEAMLINE_INPUT_HATCH` / `LUV_BEAMLINE_OUTPUT_HATCH`, filtered variant on
  `ItemList.AdvancedBeamlineOutputHatch`) reusing the wireless vacuum conveyor kit verbatim: AE2
  `item.ItemMultiMaterial` 8:47 x8, `ItemList.WormholeGenerator`, UIV sensor (input) / emitter (output) x4, UIV
  circuit x4, `wireGt16` SuperconductorUIV x64 and the advanced redstone receiver (input) / transmitter (output) cover,
  on `MUTATED_LIVING_SOLDER` (input) or `Lubricant` (output), UIV, 2 minutes. Not retiered to the hatch's own LuV/UV
  tier, so the wireless upgrade is priced as a UIV build.

### MTNanoScaleFoundry and the one-step circuit pool
- **NanoCore Talk / 与纳米核心交谈** opens from the machine button row. `MTNanoScaleFoundryGui` attaches
  `IPanelHandler.simple` only on the client. `client/nanocoretalk/NanoCoreTalkPanel` mirrors GT5U's private
  NAC scrolling terminal and Enter/exit input. Keep all chat and settings fields out of machine sync and NBT.
  `TalkStore` saves plain-text settings in `%USERPROFILE%/.messtech/nanocore-talk.json` (fallback `user.home`)
  and one `chat/<UUID>/messages.json` per conversation under that directory. History reopens a session,
  including its context. New sessions start empty. Changing the service URL or key also starts a new session.
- `TalkApi` posts directly to the configured HTTPS service or HTTP loopback on a worker thread. A bare host
  defaults to `/v1`. Chat uses `/chat/completions` and `reasoning_effort`, Responses uses `/responses` and
  `reasoning.effort`. Auto omits effort. Select levels supported by the configured provider. Context includes
  recent completed turns up to 48,000 characters with the current question. Caching enables a session
  `prompt_cache_key` plus up to 32 identical-request replies for 10 minutes in memory per saved configuration.
  Disable caching for providers that reject the extra parameter. Requests specify `store: false`, but the
  configured provider still receives the context and controls its own data retention.
- Registered as `32411`, extends `MTMultiThreadMachineBase`; `structure_string` passed through `transpose` defines
  the 32x64x32 structure (width x height x depth).
- 11 threads/circuits 1-11 = the 11 normal NAC pools (`getMaxThreadCount()` = 11); the old 12th thread is gone - the
  former "24" pool is **machine mode 1**.
- The default mode runs all 11 workers. Both sides build the same MUI2 controls. The server synchronizes
  `isAstralArrayUnlocked()` to enable the mode button after an input bus supplies an Astral Array. The button
  requests a switch and displays the mode accepted by the server. The screwdriver observes the same checks.
  Mode changes require an inactive controller. Mode 1 also requires the saved array unlock. Switching pauses
  existing workers and preserves their progress, reserves and outputs until mode 0 resumes.
- Mode 1 disables every thread, delegates to `super.checkProcessing()` -> the **main thread** runs one recipe through
  the shared GT pipeline (`mMaxProgresstime` / `mOutputItems` / `lEUt`); `getRecipeMap()` = the one-step pool,
  `canUseControllerSlotForRecipe()` false -> selector from an input bus circuit slot like an independent machine;
  `shouldDisplayCheckRecipeResult()` only true here.
- Mode 1 GUI/Waila: per-thread rows and Waila list hidden; `usesThreadedProcessing()` disables the `mtThreads`
  payload, and `getExtraWailaBody` reads the standard `machineMode` tag to add `machine.nanoscale.status.mainthread`
  ("机器主线程运行" / "Machine main thread running") only while the main recipe is active.
- `onWireCutterRightClick` refuses to remove the Astral Array while mode 1 runs; a successful extraction drops back to
  mode 0.
- Mode 0 binds **per input source**: an input bus by the circuit GT exposes for it, a programmable hatch's pattern
  buffer by its carried circuit; no machine-wide selector (the controller slot selects nothing) - several pools at
  once. `getRecipeMap()` returns null in mode 0 and the one-step map in mode 1. A switch refreshes regular
  bus and hatch filters immediately. Machine pattern inputs call `getPatternRecipeMap(configuredCircuit())`
  for a source-specific map. Only circuits 1–9 can select the one-step pool.
- Circuit routing is indexed once per processing window. The index holds live stacks and is cleared at both
  ends of the window, including a failed settlement.
- **Programmable hatches** (`IDualInputHatch`, e.g. Programmable-Hatches' pattern hatches) go into
  `mDualInputHatches`, **never** `mInputBusses` - the scheduler must read both or the hatch is invisible. Each
  `IDualInputInventory` is its own source (`DualInputBinding`): one buffer per AE pattern with its own unwrapped circuit
  beside the items, so one hatch feeds several pools; that circuit is zero-sized
  (`BufferedDualInputHatch.DualInvBuffer#programLocal`), a buffer marker beating the hatch-wide one, which falls back to
  the shared (ghost) slot. Markers never enter the ingredient list.
- Consumption from such a hatch **is** the stack decrement: `getItemInputs()` hands the live buffer stacks,
  native `GTRecipe#consumeInput` shrinks them, the hatch refills on the next AE push - GT's own dual-hatch behaviour;
  `removeResource` on top would deduct twice. Buffer fluid drains the same way (Board Processor immersion tank too).
- `checkProcessing()` keeps mode 0 on a one-second GT cycle and calls the scheduler inside the standard `checkRecipe()`
  wrapper, so `startRecipeProcessing()` / `endRecipeProcessing()` run for ME buses/hatches; `lEUt` from running task
  totals so GT drains energy normally.
- `getBusCircuitNumber` gives the backing configured circuit slot priority (`getCircuitSlot`, or backing slot 0
  for compressed buses), then scans exposed slots backwards for a physical circuit. Programmable buffers prefer
  zero-sized circuit markers, then physical circuits, then the hatch's shared circuit; another buffer's selector is
  never borrowed. Explicit circuit 0 selects no pool. Selectors stay outside the consumable item list.
- `checkAndStartThread` and mode 1's `doCheckRecipe` try each programmable buffer separately. Normal buses are
  grouped by selector; input separation tries one bus at a time. Fluid hatches follow the source colors, including
  unpainted hatches; buffer fluids are included once. Live stack identities are deduplicated. Foundry's ME snapshot
  caches are keyed by AE grid and item/fluid identity for the current processing window: only an eligible source can
  become the canonical owner; repeated hatches on one grid share its remaining stock, and independent grids retain
  separate stock. The physical manual slot of an ME bus remains a separate live input. This avoids a global
  last-hatch snapshot redirecting a colored thread's debit to a different grid or an empty unrelated hatch.
- **Matching and consumption use GT directly**: `tryStartThread` uses `maxParallelCalculatedByInputs`,
  `isRecipeInputEqual` and `consumeInput`, including ore dictionary, NBT sensitivity, alternative ingredients,
  catalysts and input chances. There is no second custom renamed-item matcher or extra `removeResource` call.
  Assembly Matrix checks its metadata tier; other pools check recipe EU tier before starting. Chance outputs use
  `ParallelHelper` and split long quantities instead of clamping totals to an int.
- Each thread runs one active recipe and uses the power panel's `getTrueParallel()` limit independently.
  Running tasks reduce the common available power. The one-step pool also uses the panel supplier with the
  shared GT under-one-tick and batch rules, including the optional one-batch calculator.
- Enabling the recipe lock binds the first successfully settled recipe in each worker and a separate recipe
  in the one-step pool. Mode changes retain bindings. Disabling the lock clears them all. `nsfRecipeLocks`
  stores GT recipe identities, including the bath and assembly tier. Inputs still use live GT matching and
  consumption. Legacy `mSingleRecipeCheck` entries migrate without their cached costs. Resolution retries
  after late registration. If the recipe changed, that pool waits and GUI/Waila prompt the player to
  check the recipe and toggle the lock. Other pools can continue.
- `NanoScaleOutput.deliver` commits the amounts accepted by protected GT output transactions. `nsfTasks`
  persists remaining item and fluid stacks. Only after both are empty does the task finish. Board tasks
  keep their original `producedItems` for the single impurity update. Old saves contain whole batches.
- Assembly Matrix applies `CircuitComponent.xorResult` after GT scales and splits output quantities. Optical
  Processor, Assembly, Computer and Mainframe each have 5000 successful rolls out of 10000. The other 5000
  yield the corresponding rework packet at the same quantity. Each resulting stack gets one roll at start.
  Output retries, reloads, Optical Organizer rework and one-step recipes never reroll. NEI shows the alternate
  result in the tooltip and badge of one slot so pattern import cannot request both results together.
- **ME settlement failures**: GT's `MTEMultiBlockBase#checkRecipe` calls `endRecipeProcessing` after
  `checkProcessing`. `MTEHatchInputBusME` / `MTEHatchInputME` extract each changed slot sequentially, and a missing
  grid or short extraction reports failure and stops the controller. Programmable Hatches'
  `MixinAwarenessForDualHatch` forwards its dual-input settlement results through `setResultIfFailure`; the new base
  waits for those hooks too. It records a fresh per-window result instead of relying on a previous
  `checkRecipeResult`, because tank filling and periodic fluid consumption also open standalone windows.
- On a failed window, all tasks **newly started in that window** are discarded, even if some ingredients were
  already extracted. Already settled worker tasks and their progress/output state remain paused. GT's stop path
  clears the controller's mode-1 outputs/progress/EU, preventing an unpaid one-step recipe from resuming. Astral Array
  unlock (`consumeAstralArrayFromBuses`) and Board tank fill (`BoardTank#fill`) publish their state only through
  `afterInputSettlement`; a failure grants neither the unlock nor the newly filled liquid.
- There is **no automatic refund**: a failing hatch may already have extracted some slots, normal inventory/buffer
  stacks may already be changed, and the hatch result exposes no per-resource receipt. Blind rollback could duplicate
  materials. Restarting after repair makes a fresh recipe/resource attempt; this does not promise lossless recovery
  from partially committed ME extraction. Existing completed worker outputs and tank flushes remain valid and are
  not recreated or undone when an unrelated input settlement fails.
- `onTaskTick` charges auxiliary fluids before progress ticks 0, 20, 40, etc. Optical Organizer retains
  two distinct chosen waters per task (`opticalWaters` NBT). Grade 3/4/5/6/7/8 base costs are
  1000/800/800/600/600/400 L per 20 progress ticks (`OPTICAL_WATER_AMOUNTS`); only the chosen pair contributes bonuses.
  Superconductor Splitter needs 1000 L Super Coolant at each boundary. All requested fluids are checked before any
  stack is changed. A short settlement stops the machine and leaves that task's boundary tick unadvanced; resuming
  retries the full boundary payment, with the partial-extraction limitation above. Power was already supplied for
  the attempted tick; earlier workers may already have advanced their own successfully supplied tick.
- `NanoScaleAuxiliary` reserves up to ceil(duration / 20) discounted payments from the starting buffer
  after recipe consumption, once per task regardless of parallel count. Its exposed live stacks may include
  shared resources provided by the hatch. Per-fluid `auxRemaining0/1` long balances survive saves. They are
  spent only on a paid progress tick. Full reserves need no input processing window. Any shortfall comes
  exclusively from unpainted and originally matching external hatches (`inputColors`), never a later pattern
  buffer. Tasks without saved reserves use those hatches and infer missing colors once.
- Board Processor uses per-thread internal immersion tanks (`BoardTankState`), not recipe fluid depletion: one per legal
  fluid, **five** since GT5U 5.09.54.183 added UU-Matter (`MTEBoardProcessorModule#LEGAL_FLUIDS`; its impurity is
  UU-Amplifier). Type list, fluid and resulting impurity live in `MTNanoScaleFoundry`'s `BOARD_TANK_FLUIDS` /
  `boardTankFluid` / `boardTankImpurity`; GUI tank grid and Waila read `getBoardTankTypeCount()`, so a new fluid is one
  table entry plus a GUI row. Tanks fill from fluid hatches and from the Board pool's pattern buffers.
- `onPostTick` checks tanks every 20 server ticks while formed, enabled and in mode 0. It opens an input
  window only for refillable baths. Live fluid debits update internal amounts after settlement. A failed
  settlement disables the controller, so automatic filling does not keep retrying while stopped. `pendingFlush`
  persists unexported impurity; output blockage prevents refilling/processing until the pending flush is fully emitted.
  `onTaskFinished` counts the original Board batch once after the last delivery. `processedItemsLong`
  retains counts with fallback to old integer saves, `boardType` retains the task's chamber, and old tasks infer the
  chamber from their output. Saves without `nsfBoardTanks` still initialize the default chambers. GUI impurity uses
  synced doubles, not a stale server-field closure.
- When there is no currently bound Board item source, common unpainted fluid hatches can prefill the baths even if
  other pools have buses installed; an active Board task retains its saved color route. Previously, the presence of
  any unrelated ordinary bus suppressed this fallback and made immersion prefilling appear broken.
- Board settings are opened with the `Baths` / `浸液` button above the five slots. `boardAutoFlush` is a server-clamped,
  NBT-persisted 1-100% impurity threshold, default 100%, shared by all five baths. Each bath has a manual flush button;
  its `flushRequested` flag is persisted. Only tasks using that bath delay the flush. Such a request blocks fresh tasks
  and fresh filling of that bath until its waste is fully emitted; other bath types remain usable. Requests run every
  20 ticks while the machine is enabled, formed and in mode 0. Lowering the automatic threshold also blocks new work
  at or above that threshold.
- Full/dirty baths are **replaced by flushing**, not consumed gradually by every board recipe. `BoardTank#flush`
  converts the whole bath to its waste (Prismatic Gas receives one quarter), then clears its impurity and processed
  count once export completes. Unlike GT's `MTEBoardProcessorModule#flushTank`, which calls `addOutputPartial` and
  immediately clears the bath even when all waste cannot fit, Foundry preserves `pendingFlush` and waits for output
  room. Status 4 explicitly means blocked waste output; adding more immersion fluid cannot clear that condition.
  Old saves rebuild derived immersion/waste stacks from tank type and clamped numeric amounts, preventing a missing
  impurity stack from making a full-dirty bath permanently unflushable.
- Impurity is `impurityAmount / fluidAmount`, not divided by the fixed capacity. Each 1000 processed outputs adds
  `floor(100 / fillFraction^1.5)` impurity, clamped to remaining liquid. At a full 1,000,000 L this is 100 L per 1000
  outputs: 100,000 outputs reach 1%, and 10,000,000 outputs reach 100%. One large parallel task can therefore fill the
  impurity meter immediately on completion. Liquid below 500,000 L cannot start work. The impurity multiplier
  `0.7 + 2*y` for y<=15%, 1 in the middle, `1 + 2*(y-0.65)` for y>=65% applies to **duration**, matching the current GT
  module's `getModuleDurationModifier`; the earlier Foundry code incorrectly applied it to EU/t.
- GUI geometry (`MTNanoScaleFoundryGui`): terminal 190x94 with player inventory; 4px padding leaves 182x86, split into
  a 138x86 scrolling text list, 4px gap and a 40x86 tank column. The tank column is a 40x14 settings button plus three
  40x24 rows (18px slots with 4px separation), totaling exactly 86px. Thread blocks have fixed available width,
  automatic wrapped text height, and collapsed disabled children; multi-output/newline/large-number rows no longer
  use a fixed 10px height or extend into the next thread. All eleven rows remain accessible by scrolling. The centered
  186x218 settings popup has a 170x160 scrolling body and close button, rather than extending outside the main panel
  to the right. Tank slots disable both container filling and draining because they are displays, not inventory tanks.
- The eleven selectors share native recipe matching, task advancement, persistence and protected output completion:

  | Circuit | Pool | Additional start/run conditions |
  |---|---|---|
  | 1 | Conversion | Zero-EU conversion remains zero-EU |
  | 2 | Assembly Matrix | Metadata tier and a 50/50 whole-stack optical rework roll |
  | 3 | Part Processor | Native item/fluid ingredients and input/output chances |
  | 4 | Board Processor | Matching bath type, >=50% liquid, below flush threshold; impurity affects duration |
  | 5 | Etching Array | Hatch tier/amperage modifiers; fluid-only inputs are no longer rejected before lookup |
  | 6 | Cutting Chamber | Native recipe fluid input required |
  | 7 | Wire Tracer | All output stacks retained, including partially delivered stacks |
  | 8 | Superconductor Splitter | 1000 L Super Coolant per 20 progress ticks, using the task reserve first |
  | 9 | Optical Organizer | Two water reserves with separate shortfalls and persistent pair bonuses |
  | 10 | Encasement Wrapper | Native multi-item/fluid match |
  | 11 | Biological Coordinator | Native medium inputs; no NAC calibration unlock is assumed |

  This table records source-reviewed paths, not eleven successful in-game recipe runs. Insufficient power leaves
  later starts waiting; missing periodic auxiliary fluids stop the controller while retaining already-paid tasks.
- Waila is shared by `MTMultiThreadMachineBase` (`getWailaNBTData` / `getExtraWailaBody`, `mtThreads` payload).
  The layout follows MMCE's `MMInfoProvider` factory overview and TOP's status-coloured recipe bars, using Waila's
  built-in `SpecialChars.TAB` columns and variable-width `TTRenderBar`. The controller's scheduler-cycle progress row
  is replaced through GT's extra-body hook. Maintenance, power, mode, structure errors and shutdown reasons use GT's
  normal path. An incomplete structure clears the extra rows through GT's normal body logic.
- The compact view shows occupied/capacity thread counts, total tasks, and at most **6** occupied threads with a
  status row and percentage bar (`WAILA_COMPACT_THREADS`). Sneaking shows every registered thread, elapsed/total
  seconds, task/parallel counts, EU/t, and up to **3** item/fluid output entries per thread (`WAILA_OUTPUT_PREVIEW`),
  followed by a remaining-entry count. Progress/duration/parallel sum **all** tasks using longs. For multiple tasks,
  the time label explicitly describes accumulated work. Output-blocked tasks are counted separately and use amber
  bars. A stopped/disabled controller shows paused tasks with grey bars and zero current thread EU/t.
- Item stacks and fluid registry names travel to the client for output-name localization. Output previews and
  machine-specific details are sent only while sneaking. Foundry hooks supply localized thread names and the Board
  Processor's immersion-fluid/impurity rows, also for an idle Board thread. Only mode 0 uses this display. Mode 1
  uses GT's recipe display and the main-thread marker. Renaming the base leaves persistent `nsfTasks` NBT intact.
- The 11 per-module NEI pools (`mt.recipe.nanoscale.*`, one per original NAC pool) copy GT5U's maps 1:1, `maxIO`
  included. Four envelopes grew in GT5U 5.09.54.183 and are mirrored: Part Processor (ident still `smdprocessor`) 1/1/0/0
  -> 6/4/3/0, Etching Array 2/1/2/0 -> 2/2/2/0, Wire Tracer 1/1/0/0 -> 2/4/0/0, Encasement Wrapper 4/1/0/0 -> 4/1/2/0.
  `maxIO` is only the NEI envelope (`RecipeMapBackend#doAdd` validates minimums, never maximums), so a stale value
  mis-draws wider recipes outside the panel. The one-step pool flattens GT5U's own maps, not these copies.
- `copyNanoScalePool` tracks source recipe identities and appends late registrations on subsequent population calls.
  Rebuilding with `buildWithAlt` and compiling directly into the target preserves alternative items/ore IDs/fluids,
  chances, NBT sensitivity, metadata, special items and enabled/hidden/fake flags. The normal builder emitter would
  discard alternatives. Assembly Matrix's fake alternatives display recipe remains present beside executable
  permutations; producer lookup excludes disabled/fake recipes from other module maps.
- `MTRecipeMaps.oneStepCircuitPoolRecipes` = the renamed one-step pool (`mt.recipe.nanoscale.onestepcircuitpool`,
  display stack = controller) with `OneStepCircuitPoolFrontend`: 9 slots per row, progress bar / single item output /
  logo on the header row, item inputs 9x6 under it, fluid inputs 9x6 below; the selector circuit is a normal recipe
  input, no special slot.
- Its recipes are **fake** (`addFakeRecipe`): `RecipeMapBackend#filterFindRecipe` and `GTRecipeLookupBuilder#add` skip
  `mFakeRecipe`, keeping pages with up to 54 item + 54 fluid inputs out of `GTRecipeLookup`. Mode 1 resolves its own
  match: `createProcessingLogic()` overrides `findRecipeMatches(map)`, scans
  `oneStepCircuitPoolRecipes.getAllRecipes()` with `GTRecipe#isRecipeInputEqual(false, false, inputFluids, inputItems)`
  and hands the winner to the shared pipeline - `MTAssFactory`'s Assembly Line shape, so parallels, overclock, void
  protection, ME buses and consumption stay GT's. `findRecipeQuery` never sees them.
- Mode 1 supplies one synthetic, zero-sized selector for the selected source group. `validateRecipe` rechecks both
  enabled state and actual input match, so recipe locking cannot bypass the current buffer/bus selector.
- Each flattened recipe has a separate `OneStepStock`. It spends leftovers before rounding up the missing
  amount and credits all guaranteed component outputs only after paying for their inputs. The quantum
  circuit's four Bundled Unity Wires need four spool splits. The 1:2:1 strands come from the same splits
  and making one Pico Circuit Rack supplies the four Compression Residues. Surplus stays within this page.
- `populateOneStepCircuitPoolRecipes()` recursively flattens every original Assembly Matrix recipe through Assembly
  Matrix + all module pools down to `CircuitComponent.realComponent` real inputs; keeps the Crystal/Wetware/Bio/Optical
  line (Processor/Assembly/Supercomputer/Mainframe) plus the special Pico/Quantum/Planck/Raw Manifold Bud products;
  drops Board Processor fluid inputs (machine-internal/NEI display only), keeps other module and Assembly Matrix
  fluids, merges duplicates and deduplicates recipes.
- The pool's inputs are registered **late**, after MessTech's own postInit: GT's `CircuitWraps` at the end of GT's
  postload, and the NAC Assembly Matrix recipes from NHCoreMod's `FMLLoadCompleteEvent` (`ScriptNanochipRecipes`); TST
  adds its own Assembly Matrix chains from the same event. `populateOneStepCircuitPoolRecipes()` defers while either is
  missing (`GT circuit wraps are not registered yet` / `the Assembly Matrix recipes are not registered yet`), and the
  real build happens only at two points that are after every mod's complete-load handler: the first client tick
  (`MTClientRecipePools`) and `FMLServerStartedEvent` (`CommonProxy#serverStarted`). Both paths are idempotent, so the
  second one is a no-op when the first already built the pool. Building inside `FMLLoadCompleteEvent` would be wrong:
  the event is dispatched mod by mod, so an early build silently bakes an incomplete pool and the "already populated"
  guard never repairs it.
- The same late build covers the other NEI-only pools a remote client cannot get from the server (recipe maps are not
  synced and NEI only shows categories that have recipes): the 11 `mt.recipe.nanoscale.*` module pools, the BEC
  (`bosesCraftingArrayRecipes`) and QFT (`qftProbabilityDestroyerRecipes`) copies, the comb pool (re-runnable) and the
  Assembly Factory's Assembly Line pages (re-runnable). All of them are built from `MTClientRecipePools` on the client
  and re-run from `CommonProxy#serverStarted` on a server.
- `packMaterialInputs()`: `MOLTEN_PREFIXES` = `bolt`, `foil`, `frameGt`, `itemCasing`, `plate`, `screw`, `wireFine` ->
  the same material's molten fluid (bolt/fine wire/screw `M / 8` = 18 mB, foil `M / 4` = 36 mB, casing `M / 2` = 72 mB,
  plate `M * 1` = 144 mB, frame box `M * 2` = 288 mB, computed as `prefix.getMaterialAmount() * INGOTS / GTValues.M`).
  Wires: 1x -> 16x (16:1, remainder stays 1x) only for `Superconductor*` (`CircuitComponent` SuperconductorLuV..UMV);
  the rest melt, as the NAC chains' SpaceTime (时空) and Infinity (无尽) wires do. `packChips()`: walks
  `bartworks.system.material.CircuitGeneration.CircuitWraps#VALUES` (chip -> wrap, cached in `chipWraps`) - 16 wrapped
  parts (RAM/NOR/NAND chips, CPUs, circuit boards, SMD parts) = one wrap + `1 * HALF_INGOTS` = 72 mB molten
  polyethylene, exactly GT's `CircuitWraps#registerWrapRecipe` (16 parts + circuit 16 + 1 * HALF_INGOTS; that circuit is
  its selector, the machine's own slot already carrying the pool selector). Amounts identical
  (`16 x 1x wire == 1 x 16x wire`, wrap = 16 parts + polyethylene); same-material entries merge, a remainder keeps its
  item form, no molten form -> item kept. `chipWraps` is built first and the build deferred while empty (GT registers
  the wraps at the end of its postload), so the fallback pass has them instead of baking plain chips in. Lookup:
  `GTOreDictUnificator.getAssociation()`, else `moltenOfName()` parses the ore dictionary name (`boltRhugnor`,
  `screwQuantum`) -> `Materials.get()` / case-insensitive `Materials.values()` -> GT++ `Material.mMaterialsByName` /
  `mMaterialCache` (`getFluidStack`) - GT++ materials (Rhugnor, Quantum, AstralTitanium, ...) are **not** GT `Materials`
  and carry no `ItemData`.
- Recursive expansion and packed molten/polyethylene quantities use exact long arithmetic and split large stacks.
  `OneStepPower` preserves the nominal energy of an expanded recipe above int EU/t by rounding up its duration at
  RECIPE_MAX and then rounding up EU/t at that duration. This keeps selector 8 (Planck) available. Unrepresentable
  durations or energy totals are rejected. Sorted signatures retain repeated split entries.
- Both modes try input groups separately by circuit and dye color. Uncolored inputs are shared. Auxiliary fluids
  follow the active task's colors. ME fluid snapshots are deduplicated by network and tagged fluid identity.
  A recipe requiring ambiguous tags of the same fluid cannot safely use GT's fluid-only parallel calculation.
- Input order is normalised after packing: merged again (packing can duplicate 16x/leftover wires) and sorted by
  display name, so a part family (both RAM chips, every superconductor wire, every board) stays adjacent, then by ore
  dictionary signature, item and amount; fluids by localized name.
- NEI page order from `recipeComparator`: selector levels 1-5 (Processor/Assembly/Supercomputer/Mainframe, then the
  original GT ladder), then one selector per special chain (6 Pico, 7 Quantum, 8 Planck, 9 Raw Manifold Bud) last.
- Selector 1-9; every flattened recipe carries it as a real `GTRecipeBuilder.circuit(n)` input, so it matches like any
  GT machine (the bus circuit slot satisfies the input and is never consumed). `getOneStepCircuitLevel()` returns 5 for
  `CircuitCalibration.PRIMITIVE` (original GT ladder: Nand chip / Microprocessor / IntegratedProcessor / NanoProcessor /
  QuantumProcessor), 1-4 by name, and one dedicated circuit per special chain,
  `MTRecipeMaps.ONE_STEP_PICO_CIRCUIT_LEVEL` .. `ONE_STEP_RAW_MANIFOLD_BUD_CIRCUIT_LEVEL` (= 6-9). The specials **used
  to share 6**, but the Quantum page flattens the whole Pico chain into its own inputs (the Quantum chain consumes Pico
  circuits through the Pico Circuit Rack), so its inputs are a superset of the Pico page's: a shared selector matched
  the cheaper Pico page first and no Quantum circuit was ever made. The selector is the only thing that can tell the
  two apart - do not fold them back under one number.
- Measured max IO before packing: 61 distinct item inputs / 24 distinct fluid inputs (PlanckCircuit, after the producer
  lookup learned to follow every output slot of a multi-output module recipe). Packing moves entries from the item grid
  into the fluid grid, so the map is declared `maxIO(54, 1, 54, 0)` = 9x6 item + 9x6 fluid rows; the even split keeps
  the page height at 254 with room on both sides. The 61/24 were measured with packing off and no longer describe the
  pool; only the capacity matters. The circuit input takes one of the 54 item slots. `OneStepCircuitPoolFrontend` owns
  the constants (`maxIO`, slot positions, recipe background 170x254, NEI panel height), and
  `populateOneStepCircuitPoolRecipes()` logs a recipe's name with both counts if it grows past the capacity - the only
  place a current peak shows up.

- Verification (2026-12-05): `gradlew.bat --gradle-user-home D:\gradle_cache spotlessApply compileJava` passed for
  the combined rename/Waila/workflow/settlement changes, and passed again after the GUI/bath-settings/per-grid-ME/
  task-color/rotating-scheduler review. `git diff --check` passed; the eleven selector-to-pool registrations, terminal
  dimensions and GUI language-key coverage were checked directly from source. Source review covered GT5U
  5.09.54.264 ME item/fluid end hooks and Programmable Hatches' dual-input mixin/stocking/shared settlement paths.
  No new harness was added or run. In-client Waila layout, real ME disconnection/short extraction, mixed normal/ME
  inputs, restart/reload at auxiliary-fluid boundaries and blocked-output recovery remain runtime checks, not
  verified gameplay results.

### Ultimate Pattern Terminal (终极样板编码终端)
- AE **cable part**, not a block: `PartUltimatePatternTerminal extends PartPatternTerminal` + `IPatternTerminalEx`;
  `ItemUltimatePatternTerminal` = `IPartItem`; `ApiPart#placeBus` on the clicked side's cable bus, AE's `BusRenderer` draws
  it in the inventory; host tile = AE's cable bus. Takes a channel, pulls blank patterns, writes AE's encoded pattern item back.
- Copied from AE's `PartPatternTerminalEx` (template, not superclass - GTNL bullet): `GUI_PATTERN_TERMINAL_EX` bridge,
  forced processing mode, `exPatternTerminalCall`'s orientation pick, NBT keys, GUI icon. Not carried over from
  GT-Not-Leisure: Avaritia 9x9 crafting mode, `DireCraftPattern`, mode button, both NEI overlays.
- **Input** grid 4x4 x `INPUT_PAGES` (8) = 128 cells (AE: 4x4 x 2 = 32) for the Nano-Scale Foundry one-step pool (54 item +
  54 fluid inputs); **outputs** = AE's 4x4 x 2 = 32 cells and placement; inverted flag + active page in own fields, so a flip
  loses nothing (AE's `PartPatternTerminalEx#setInverted` clears every input cell past the collapsed layout).
- Not extending `PartPatternTerminalEx` also dodges other mods' `instanceof PartPatternTerminalEx` gates. GTNL's
  `enableProcessingPatternCapacityMixin` (default on) resizes **every** `PartPatternTerminalEx`'s `crafting`/`output`
  `IAEStackInventory` to `16 x multiplier` cells when the container is constructed, clamping saved NBT to it -> 128 to 32
  cells under an eight-page GUI -> page three threw `ArrayIndexOutOfBoundsException: Index 32 out of bounds for length 32`
  (`IAEStackInventory#getAEStackInSlot`, virtual pattern slot). Plain `PartPatternTerminal` escapes it; GTNL's
  container/GUI page-count mixins are harmless (own container + GUI override the counts in subclasses).
- GUI + container own, no AE mixins (`MixinContainerPatternTermEx` / `MixinGuiPatternTermEx`, group
  `Mixins.ULTIMATE_PATTERN_TERMINAL`: gone):
  - `GuiUltimatePatternTerminal` = copy of AE rv3-beta-1080-GTNH's `GuiPatternTermEx` (`extends GuiPatternTerm`) owning
    what subclassing cannot reach: the private `processingScrollBar` range (container page count, eight pages) and the
    client-side container class.
  - `ContainerUltimatePatternTerminal extends ContainerPatternTermEx` answers **both** page counts from the part (AE inlines
    `PartPatternTerminalEx.exPatternInputsPages` = 2 / `exPatternOutputPages` = 2); outputs stay 2, answering them keeps
    GTNL's mixin out. `CommonProxy` builds it server-side, the GUI client-side; sync handlers, pattern slots, virtual-slot
    write path = AE's.
  Netting: no shared AE class patched -> AE's extended terminal (AE2FC's fluid one, addons') unaffected.
- Input layout (`GuiUltimatePatternTerminal`): normal layout pages the eight 4x4 input grids as-is; inverted layout
  exposes all 128 cells in 32 pages of four inputs. Switching layouts preserves the corresponding input group. Outputs
  are grouped four logical input pages per output page: the normal four-cell output column walks all 32 output cells
  (pages 0-3 -> outputs 0-15, 4-7 -> 16-31), while four consecutive inverted views share the same logical page and
  output page.
- Open path: Forge, not AE's `GuiBridge` (container->GUI class by name; a new terminal would touch AE's own):
  `PartUltimatePatternTerminal#onPartActivate` packs the side above `GUI_ULTIMATE_PATTERN_TERMINAL` (20) and
  `player.openGui`s every click incl. sneak (AE's path -> AE's two input pages = a quarter of the grid).
  `CommonProxy`/`ClientProxy`: `Platform.getPartFromTE` for the part, `ContainerUltimatePatternTerminal` to the server, plus
  the `ContainerOpenContext` a Forge `IGuiHandler` GUI must set itself (AE fills it only in `Platform#openGUI`; missing ->
  middle-click "how many to craft" on the blank pattern slot NPEs). `getGui(player)` first -> craft permission stays AE's.
  `ContainerUltimatePatternTerminal#createPrimaryGui` supplies the terminal icon and reopens this Forge GUI from AE
  sub-screens, since AE's class-to-`GuiBridge` lookup does not include the custom container.
- Pattern NBT = AE's (`PatternEncodingHelper`: `in`/`out` of `IAEStack#toNBTGeneric()`, no `crafting` key, item
  `encodedUltimatePattern`); expected outputs hand-placed or NEI-imported - no crafting page.
- Artwork: AE's `appliedenergistics2:ItemPart.PatternTerminalEx` sprite (number 0, block atlas), cable face
  `PartPatternTerm_Bright`, GUI `pattern3.png`/`pattern4.png`. **No `blocks/` prefix in a texture name**: both atlases
  prepend `textures/blocks`, so `appliedenergistics2:PartPatternTerm_Bright` ->
  `assets/appliedenergistics2/textures/blocks/PartPatternTerm_Bright.png`; `appliedenergistics2:blocks/...` wants a
  non-existent `textures/blocks/blocks/` -> purple-black missing texture (`CableBusTextures.registerIcon` names it alike).
- Recipe unchanged (titanium frame around AE's extended pattern terminal part, two Engineering Processors, one Calculation
  Processor, one Pattern Capacity Card) -> part item, registry name `UltimatePatternTerminal`; existing worlds lose the old
  block, no migration.
- NEI: `NEI_MessTechConfig` makes **every GT machine recipe page** transferable (Nano-Scale Foundry one-step pool included)
  via `RecipeCategory.ALL_RECIPE_CATEGORIES`, taking categories whose frontend registers NEI pages (like
  NotEnoughEnergistics picks idents); each gets `API.registerGuiOverlay` (`RecipeInfo` matches GUI exact class + page
  unlocalized name) + `API.registerGuiOverlayHandler` (transfer button). Unregistered ident -> no button; no
  `addRecipeCatalyst` deliberately - pattern terminal, not a machine.
- Handler by pack: **NotEnoughEnergistics** (GTNH transfer, now a dependency) registers `NEEPatternTerminalHandler.instance`
  over NEU's idents (`RecipeProcessor`'s processors + a null ident, minus the two crafting idents - no crafting), so NEU's
  options apply; without NEU this mod's `PatternImportOverlayHandler` takes GT categories only (reads GT's
  `FixedPositionedStack` flags, absent elsewhere). NEU registers only for AE's terminal classes, NEI matches by exact class
  -> explicit idents here.
- Import into input cells 0, 1, 2 .. in page reading order (top to bottom, left to right), not by panel position: pages are
  four cells wide, GT panels much wider, so a positional copy scatters ingredients over empty cells. Ingredients from GT
  (`PatternImportOverlayHandler#isIngredient`): item/fluid inputs = a `GTNEIDefaultHandler.FixedPositionedStack` with
  `isInput` true, outputs false; `isNotConsumed()` drops "required but not consumed" ones (mold, programming circuit ...) -
  GT marks them zero size/amount, a pattern holding them would consume them; NEU defaults alike.
- **Never test that by position against the frontend's constants**: GT NEI slots = frontend position +
  `GTNEIDefaultHandler.WINDOW_OFFSET` (`(-5, -11)`, panel interior) + the pixel `FixedPositionedStack` adds -> item panel at
  `rely` 16, not `ITEM_Y` 26, both panels' first column at `relx` -1; a filter from
  `ITEM_X`/`ITEM_Y`/`itemRows()`/`fluidRows()` misses the whole first item row (9 of 9), the first item of every following
  row and the first fluid of every fluid row, and a page whose item inputs fit those ten slots lost every item, keeping only
  fluids. The same offset imports for free the extra rows GT adds beyond the pool's `maxIO` - nothing is measured against the
  pool's rectangles any more.
- Result too, but **not** from `IRecipeHandler#getResultStack` alone: `GTNEIDefaultHandler.CachedDefaultRecipe#getResult()`
  answers `null` (the item output is drawn as an "other stack"), so `getResultStack` + `getOtherStacks`, in that order -
  first only left the output grid empty and AE encoded an input-only tunnel pattern, no processing pattern.
- Server payload (`PatternImportHandler`): one compound, `in` + `out`, cell index -> ItemStack, so no geometry server side;
  target via `player.openContainer instanceof ContainerPatternTerm` + part check, then `inputsSync`/`outputsSync` dirty; the
  overlay recognises its GUI by class.
- Count **again** per cell under `PatternImportHandler.COUNT_KEY` (`MTCount`, a long) by
  `PatternImportHandler#writeCell`/`#readCell`: 1.7.10 stores `ItemStack`'s count in the NBT **byte** `Count`
  (`ItemStack#writeToNBT` line 178) and reads it as a byte, so outside -128..127 it changes (1024 and 4096 -> 0, 1025 and
  4097 -> 1), and the flattened pool uses those (Planck chain's page: 1024 Optical Fiber Cables, 4096 ASoC RAMs). Such a
  cell then showed a bare item (AE draws an amount only for `stackSize > 1`; `AEItemStack#drawInGui` forces the icon count
  to 1 via `AEStack#drawOverlayInGui`, from `VirtualMESlot#drawStackAndOverlay`) and the encoded pattern got `Cnt: 0` -
  material gone. AE's writes keep the size in the long `Cnt` with `Count: 0` on purpose (`PatternHelper` restores from
  `Cnt`), so counts survive only inside AE stacks; the NEI payload is the one hop through a vanilla `ItemStack`. `readCell`
  settles a missing/zero count on 1 (zero-count is not encodable) and reports a cell with no inventory room.
- Import sets **processing** mode first (`ContainerPatternTerm#setCraftingMode(false)`), like NotEnoughEnergistics: a pool
  page is a machine recipe, and in crafting mode AE's next `detectAndSendChanges()` mirrors the first nine cells into the
  matrix (`copyToMatrix`), clamping to 1 and clearing non-items. `PartPatternTerminalEx` already defaults to it - this guards
  hand-switched terminals.
### MTProtocolCore (协议核心 / Protocol Core)
- 16 x 52 x 16 beacon-tower multiblock on the `MachineTemplate` skeleton that turns the placer's GT5U wireless EU
  network into wired power for a whole team. Registered as `MT_ID + 80`, item name and machine type "协议核心" /
  "Protocol Core". Code `common/machine/MTProtocolCore.java`, GUI `common/gui/MTProtocolCoreGui.java`.
- Structure: the structure dump's `transpose`d scan (52 layers x 16 rows x 16 wide), controller `~` at `(8, 49, 4)`.
  `X` (the two slots flanking the controller) accepts `Energy` / `InputBus` / `OutputBus` over a lapis-block fill, but
  `checkMachine()` now only calls `checkPiece(...)`: there is **no** energy hatch requirement any more (the old
  `checkHasEnergyHatch` call is gone), the slots may stay empty. An energy hatch may still sit in an `X` slot - it is
  then charged like any other target hatch of the placer.
- `Y` = the six beacons: a custom `IStructureElement` accepting any `BlockBeacon` + `TileEntityBeacon` pair (the
  123Technology `OTEMegaNineInOne` pattern), so vanilla beacons, Et Futurum's New Beacon and other mods' beacons pass;
  hints/autoplace use `Blocks.beacon` (Et Futurum's world listener turns it into the New Beacon).
- Block mapping from the dump's unlocalized names: Et Futurum `ModBlocks.CHAIN` / `TRAPDOOR_DARK_OAK` /
  `DEEPSLATE_BRICK_WALL` / `DEEPSLATE_BRICKS` / `END_ROD` / `STONE_WALL_2:1` (its meta 1 = diorite wall) /
  `IRON_TRAPDOOR` / `SMOOTH_STONE`; the un-prefixed `tile.prismarine` / `tile.stone*` names are Botania's 1.8 decor
  (`ModBlocks.prismarine:0`, `ModFluffBlocks.prismarineStairs:0`, `ModFluffBlocks.stone:4/5/6` =
  polished andesite/basalt/diorite, `ModFluffBlocks.stoneStairs[6]:0` = diorite brick stairs); the rest are vanilla
  blocks plus `Casings.SolidSteelMachineCasing` for the shell.
- `G` / `K` / `L` are resolved at runtime with `common/util/MTStructureBlocks.ofBlockOrAir`: GTNH 2.9.0's shipped
  `config/etfuturum/blocksitems.cfg` turns `enableIronTrapdoor`, `enableVanillaTrapdoors` and `enableStones` off, so
  `ModBlocks.TRAPDOOR_DARK_OAK` / `STONE_WALL_2` / `IRON_TRAPDOOR` exist as objects but are never registered (no
  item). Feeding such a block to StructureLib's autoplace throws `IllegalArgumentException` ("not an ItemBlock") from
  `StructureUtility.survivalPlaceBlock`, which crashed the NEI preview (and would crash a survival build). The helper
  therefore prefers the Et Futurum block while it has an item and otherwise takes the first placeable alternative:
  Twilight Forest `TFBlocks.trapdoorDarkwood` (dark wood trapdoor), Botania `ModFluffBlocks.stoneWall:2` (diorite
  wall) and registry name `malisisdoors:iron_trapdoor` (the pack's replacement for Et Futurum's); with no alternative
  at all the position degrades to air so the structure still forms instead of throwing.
- Skin: solid steel machine casing everywhere; the controller's front face additionally carries
  `assets/messtech/textures/blocks/iconsets/controllerFaces/ProtocolCoreOverlay.png` (registered with
  `Textures.BlockIcons.custom("messtech", ...)` in `registerIcons`, added only when `side == facing` in `getTexture`).
- Power: none. `checkProcessing()` only fills the GT round (`mEUt = lEUt = 0`, `mEfficiency = mEfficiencyIncrease =
  10000`, `mMaxProgresstime = ROUND_TICKS` = 20) and returns `SUCCESSFUL`; the round is nothing but the clock that keeps
  `onRunningTick` coming, and GT restarts it immediately after it ends. The machine is only the wireless -> wired
  converter, so `onRunningTick` calls `super` first (a no-op at `mEUt == 0`) and then delivers.
- Delivery (`deliverEnergy()`, every running tick, server side): for every cached target hatch
  `potentialCharge()` = `min(getEUCapacity() - getStoredEU(), getInputVoltage() * getInputAmperage())` - exactly what a
  cable sitting on that hatch could push - summed into `needed`; then one
  `WirelessNetworkManager.addEUToGlobalEnergyMap(ownerUUID, -deliverable)` and the same EU handed out with
  `base.increaseStoredEnergyUnits(amount, true)`. 1:1, no loss, no conversion, no fuel; hatches are charged in list
  order and the batch is trimmed to the balance, so a nearly empty network still delivers its remainder instead of
  nothing.
  - The per-tick cadence is required, not a style choice: `MTEHatchEnergy.maxEUStore() = 512 + V[tier] * 8` with
    `maxAmperesIn() = 2`, and `MTEHatchEnergyMulti.maxEUStore() = 512 + V[tier] * 4 * A` with
    `maxAmperesIn() = A + (A >> 2)`; refilling in bulk every N ticks would leave the supplied machine dry in between.
    The reference is NL's `WirelessMultiEnergyCover` (4 A wireless energy cover): same "voltage x rated amperes per
    tick" intake, and the `WirelessNetworkManager.ticks_between_energy_addition` (2000 ticks) batching GT's own wireless
    hatches use is deliberately **not** applied here.
- Targets: every `TARGET_REFRESH_INTERVAL` (100) ticks `refreshTargets()` walks
  `MinecraftServer.getServer().worldServers` -> `world.loadedTileEntityList` (loaded chunks only) and keeps every
  `MetaTileEntity` that is an `MTEHatchEnergy` or a tecTech `MTEHatchEnergyMulti`. Three subclasses are filtered out by
  `isTargetHatch()`: `MTEHatchEnergyDebug` (it already supplies unlimited EU to the machine it sits in, charging it
  would burn network EU for nothing), plus `MTEWirelessEnergy` and the tecTech `MTEHatchWirelessMulti` (both pull from
  the wireless network themselves, so charging them as well would make the network pay twice). The wired laser tunnel
  `MTEHatchEnergyTunnel` stays in - it is a real wired intake. A hatch counts when its **own**
  `IGregTechTileEntity#getOwnerUuid()` - set by `ItemMachines` on placement - is in the team set, so hatches placed by
  players outside the team are never charged. Chunk unload/load simply removes/adds the hatch at the next scan, and the
  cached list is pruned per tick on `isValid()`.
- Team: the placer's GTNHLib team. `refreshTeamMembers()` scans `TeamManager.getTeamMap()` for a team whose
  `isMember(owner)` is true and copies `getMembers()`; without a team the set is only the placer, so single player still
  works. `TeamManager.getTeamByPlayer` is deliberately not used - it logs `GTNHLib.LOG.error` for every player without a
  team, and this runs every 100 ticks. Team members do not have to be online; only the target hatches must be loaded.
  `ownerUUID` = the controller's `getOwnerUuid()`, registered once with `WirelessNetworkManager.strongCheckOrAddUser`;
  reads and writes go through that UUID (`getUserEU` / `addEUToGlobalEnergyMap` map it through the deprecated
  `SpaceProjectManager.getLeader`, i.e. the player's own wireless network unless a GT space-project team is involved -
  the same behaviour as `MTWirelessMultiMachineBase`).
- Empty network: the batch is capped by `available.bitLength() >= 63 ? Long.MAX_VALUE : available.longValue()`, so an
  empty network simply means 0 EU that tick. Nothing shuts down, no failure result, and the delivery resumes on its own
  as soon as the network is charged again.
- Failure results: only `protocolcore_no_owner` (no placer UUID yet) and `protocolcore_no_targets` (no loaded team hatch)
  make `checkProcessing()` fail; both are `SimpleCheckRecipeResult.ofFailure(...)` localized through
  `GT5U.gui.text.recipe_result.*` in both lang files. While the machine idles, `onPostTick` pushes
  `scheduleRecipeCheckImmediate()` every 100 ticks - GT5U 2.9's recipe checks are event driven, so a hatch that appears
  later (or a network that just got charged) would otherwise not be noticed until the machine is toggled.
- GUI: `MTProtocolCoreGui` is read-only - it adds no buttons, no sub panels and no button column of its own (GT's own
  machine buttons stay). `createTerminalTextWidget()` puts the seven status lines (state / team / placer / target
  hatches / wireless balance / EU/t / total delivered) in front of GT's own terminal children through
  `ListWidget#children`. All four numbers are pushed as `StringSyncValue` (team and placer as well, the state line uses
  GT's `machineActive`): the strings are refreshed server side every 20 ticks by `refreshDisplayCache()` and
  pre-formatted with `NumberFormatUtil.formatNumber(Number)`, which is what gives them the thousands separators
  (`1,000,000`, and exponential above 1T per GTNHLib's config) - the raw `long`/`int` is never drawn directly.
- No NBT at all: the owner, the team member set, the target list, the output rate and the total are runtime state,
  rebuilt from the world on the first tick. The old `protocolEffects` compound is gone.
- Tooltip: house style, one `translateToLocal` key per line (`machine.protocolcore.tooltip.*` plus
  `machine.protocolcore.structure`); `getInfoData()` (scanner / WAILA) reports the same numbers through
  `machine.protocolcore.info.*`.
- `MTProtocolBeacon` (`common/machine`, **unregistered draft** - no `MTItemList` / `MTMachineLoader` entry, no lang keys,
  no `getGui()` override so it uses the plain base GUI) is the scrap copy that keeps the removed potion-effect
  implementation for reference: 1 A power draw at the highest energy hatch tier, round length `BASE_ROUND_SECONDS = 500`
  doubled per enabled effect and halved per hatch tier above EV, the per-effect enable / blacklist-whitelist windows with
  the `protocolEffects` NBT compound, and the `isEffectApplyable` potion-id round-trip guard for Hodgepodge's
  `fixPotionLimit` (with EndlessIDs + Thaumcraft potions at ids >= 1000, an id above 255 gets `& 0xFF`-mangled - 1004
  becomes 236 - and the next entity tick NPEs in `PotionEffect#onUpdate`). It must keep compiling; nothing loads it.
  It reuses the same `structure_string` / `MTStructureBlocks` fallbacks as `MTProtocolCore`, so keep both in sync.

### Blocks
- `AssMatrixBlock` (Tier 1) / `AdvAssMatrixBlock` (Tier 2).
- Static helpers: `getBlock()`, `getItem()`, `getItemStack()`, `getItemStack(int)`.
- Added to `MTItemList` as `AssMatrixBlock`, `AdvAssMatrixBlock`.

## NEI collapsible item groups (物品折叠：模块仓与 NAC 部件)

NEI has no API for the collapsible item groups, so the groups are installed the way Twist Space Technology does it:
`NEI_MessTechConfig#loadConfig()` (an `IConfigureNEI`) calls `MTNEICollapsibleItems#load()`, which rewrites
`config/NEI/collapsibleitems.cfg` with a marker block (`# BEGIN/END MESSTECH COLLAPSIBLE ITEMS`). NEI's plugin loader
runs every `loadConfig()` and only then `CollapsibleItems.load()`, which parses that file - so the groups are live in the
same startup. `MTNEICollapsibleConfig` is the pure text part: it replaces/append the block and leaves the GTNH groups,
other mods' blocks and player edits alone.

- The block format is NEI's: before each filter line an optional `; {"unlocalizedName": "..."}` line names the group
  (resolved against the client language, hence the `messtech.nei.collapsible.*` keys in both lang files), then one
  `ItemStackFilterParser` expression per group. NEI strips `#` comments before parsing, so the markers are invisible to
  it. If the file does not exist yet the NEI jar's `/assets/nei/cfg/collapsibleitems.cfg` is the base (NEI would copy it
  later anyway); writes go through a temp file + atomic move, and a file whose content is unchanged is left untouched.
- Groups: speed module hatches, EU discount module hatches and parallel control module hatches, each folded over its ten
  IV..MAX tiers with exact `<gregtech:gt.blockmachines:meta>` selectors computed from `MTItemList.SPEED_MODULES` /
  `EU_MODULES` / `PARALLEL_MODULES` (so moving `MT_ID` cannot leave stale ids); NAC components fold all 105
  `CircuitComponent` metadata values of `MTNACComponentItem` with one item-wide `r/^<registry name>$/` filter. Groups are
  collapsed by default (`expanded` defaults to false in NEI).
- Only the item panel is affected - recipe pages, catalysts and every real stack keep working. The rewrite is idempotent:
  the same groups produce the same file, so nothing is written after the first launch. Parallel NEI plugins
  (`loadPluginsInParallel`) could in theory race another mod writing the same file; their blocks are regenerated on the
  next launch, the marker design is the same one TST uses.

## Item ore dictionary filter groups (`playerArmor` / `sword` / `unstackableItem`)

`MTItemOreDictGroups#register()` (called from `MessTech#completeInit` = `FMLLoadCompleteEvent`, gated by
`Config.general.ITEM_OREDICT_GROUPS`, default on) walks `GameData.getItemRegistry()` once and registers three ore
dictionary entries, so one entry selects a whole category in an ore dictionary filter:

- `playerArmor` - every item whose class extends vanilla `ItemArmor` (GT's `MechArmorBase` / `ItemEnergyArmor` extend
  it, so GT armor counts).
- `sword` - every item whose class extends vanilla `ItemSword`; GT's own swords are `MetaGeneratedTool` and are **not**
  included.
- `unstackableItem` - every item whose max stack size is 1 (`new ItemStack(item).getMaxStackSize()`); a superset of the
  two categories above, plus bows, tools, books and whatever else only stacks to one.

Each item is registered once with `OreDictionary.WILDCARD_VALUE` metadata: armor and swords are damageable, so the
stack in play can carry any damage value and only the wildcard entry matches through `OreDictionary#getOreIDs` (the
lookup checks both the item-wide and the meta-specific registration). Items the game registry does not know are
skipped - the ore dictionary rejects their stacks with a big warning. The scan is pack-wide (every loaded mod), so it
runs at load complete, when every mod's items exist.

The armor tag is `playerArmor`, not `armor`, on purpose: `OrePrefixes.armor` owns the name `armor` in GT5U, and
`OreDictRegistrationHandler` treats a prefix used as a full ore dictionary name as invalid - it renames the stacks
registered under that name to "Invalid OreDictionary Tag" (matching is unaffected, only the display name of the ore
dictionary pile copies is). `sword` and `unstackableItem` match no GT prefix; GT only logs its "prefix is null" line for
them, and that logger (`Gregtech.general.loggingOreDict`) is off by default.

## GT5U API knowledge

- Upstream `MTEMultiBlockBase#getWailaBody` reads `tag.getString("mode")` - write the mode as a string name, not an integer,
  to avoid `运行模式: 0/1`; `tag.setString("mode", getMachineModeName(...))`.
- `ProcessingLogic#findRecipeMatches` uses `findRecipeQuery`; fake recipes are not found.
- NEI `GTNEIDefaultHandler` reads `getRecipesByCategory(defaultCategory)`. Re-tag copied recipes.
- `MTEHatchDataAccess#getAssemblyLineRecipes()` reads data sticks in the hatch.
- Original Assembly Line is ordered by input bus slots; unordered AL must use `ProcessingLogic` / `getStoredInputs`.
- `MTEHatchInputBusDebug` phantom inventory: `getStackInSlot()` returns copies with huge stack size; the standard
  `getStoredInputs()` / `depleteInput()` handle it.
- `COAL_CASING_TIER` aliased to `GTRecipe.mSpecialValue`.
- `RecipeMaps.scannerFakeRecipes` / `assemblylineVisualRecipes` are visual/NEI pools.
- Wireless helpers: `processInitialSettings`, `getUserEU`, `addEUToGlobalEnergyMap`; safe order = validate balance first,
  then deduct + consume.

## Own-code conventions

1. Reuse GT methods (`depleteInput`, `ProcessingLogic`, `getStoredInputs`, `findRecipeQuery`), never manual inventory/fluid
   code.
2. Waila mode as a string, never an integer (see above).
3. Real recipes for processing, fake ones only for NEI.
4. Re-tag copied recipes to the target map's `RecipeCategory`.
5. One registration path: `postInit -> MTMachineLoader.loadMachines()`.
6. Do not commit randomly: `git fetch origin` was requested, not `git commit`.
7. Borrowed face art keeps the machine's own casing as base layer: `MTNQDAFReactor` = Antimatter Generator fusion overlay on
   Naquadah Fuel Refinery Casing, `MTReactor` = neutron activator art on its existing casing; never import the donor's
   casing. When the *machine itself* changes structure the layer may follow: `MTChemicalTwister` = QFT face on the
   BulkProductionFrame, its level 2 shell's casing.
8. `HatchElementBuilder#casingIndex` > 0 only, and `Casings#getTextureId()` throws for casings declared `-1` (GT++:
   `SpaceTimeContinuumRipper`, `ForceFieldGlass`, `BulkProductionFrame`, `SpaceTimeBendingCore`, `NeutronShieldingCore` ...
   have no GT casing texture page entry). Such a `textureId` sits in the structure definition's static initialiser -> mod
   loading fails with `ExceptionInInitializerError: IllegalArgumentException` (crashed once in `MTChemicalTwister`). Use
   `TAE.getIndexFromPage(page, slot)`: GT++ casings live at `64 + page * 16 + slot` (e.g. `TAE.getIndexFromPage(0, 10)` = 74,
   GT++'s Quantum Force Transformer index for the SpaceTimeContinuumRipper's hatch host). Texture-less casings are fine as
   `.asElement()` or the `buildAndChain` block - only the hatch texture index needs a real one. `textureId == -1` usually
   means **no** registered slot either (`BulkProductionFrame` = `blockCasings2Misc:12`; `GregtechMetaCasingBlocks2` skips
   meta 12, so `getCasingTextureForId(TAE.getIndexFromPage(1, 12))` is null): copy the block with
   `TextureFactory.of(casing.getBlock(), casing.getBlockMeta())`, as the level 2 controller casing does.
9. A lazily created `IIconContainer` is never stitched: `TexturesGtBlock.CustomIcon` adds itself to
   `GregTechAPI.sGTBlockIconload` in its constructor and GT walks that list only in `BlockMachines#registerBlockIcons`
   during the icon load phase, so reading such a field in `getTexture(...)` (first frame) leaves it `null`. Icon containers
   not forced by the donor mod belong in `static final` fields of a class loaded while the mods load (ours are:
   `MTMachineLoader` runs from `postInit`, before the client's first resource reload). `MTAssFactory`'s inline
   `TexturesGtBlock.oMCAQFT*` reads work only because such a field loads the class early - do not copy that.
10. Render-only machine state -> `getUpdateData()`/`onValueUpdate(byte)`, not a custom packet: GT compares the byte every tick
   (`handleUpdateDataChangeServer`), sends `CHANGE_CUSTOM_DATA` on change and writes it into the tile data packet, so it
   survives a chunk reload for free. Values masked with `0x7F`; structure checks never run on the client, so the client has
   to be told.
11. Verify with the build, not harnesses: `gradlew compileJava` is the check; no new `tools/**` verifiers, no extending
    existing ones, no `tools/**` sweep unless asked. `gradlew spotlessApply spotlessCheck checkstyleMain processResources` =
    full build or hand-over. Harnesses stay in `tools/**`, on request only (see `AGENTS.md`).
12. Item **count** never rides in a vanilla `ItemStack` NBT tag: 1.7.10 writes `Count` as a byte, so outside -128..127 it
    changes (1024 and 4096 -> 0). GTNH recipes use those (Nano-Scale Foundry one-step circuit pool: 1024 and 4096 counts), so
    client->server transfers carry the count in their own `long` tag next to the vanilla NBT
    (`PatternImportHandler#writeCell`/`#readCell`, like NotEnoughEnergistics in
    `ItemUtils#writeItemStackToNBT`/`#loadItemStackFromNBT`). AE's NBT unaffected: size in the long `Cnt`, `Count` 0 on
    purpose.
13. Config is `com.MessTech.init.Config`, GTNHLib's annotation config (`com.gtnewhorizon.gtnhlib.config`): the nested
    classes are the categories (`general`, `machines` with the `reactor` subcategory, `voidstarbow`, `gameconsole`) and
    the Java field names **are** the `.cfg` property names, so renaming a field breaks existing configs. Reference
    options as `Config.<category>.<FIELD>` (e.g. `Config.machines.ENABLE_ONE_BATCH_CALCULATOR`). It is registered in
    `CommonProxy#preInit`; the in-game screen is `@Mod(guiFactory = "com.MessTech.client.gui.config.MTGuiFactory")` +
    `MTGuiClientConfig` (GTNHLib `SimpleGuiConfig`). Titles come from `@Config.LangKeyPattern("%mod.config.%cat.%field")`
    and the `messtech.config.<category>.<field>` keys, which **must be localized in both** lang files (categories, every
    field title, and `.tooltip` when a comment override is wanted). The old top-level `[reactor]` category is now
    `[machines.reactor]`, so a pre-migration config's reactor values reset to their defaults once.

## Known pending / open items

- The module system (`MTModuleMultiMachineBase`) has its three standard hatches with TST's values and an `IHatchElement`, but
  no machine uses it yet: the module slot still needs wiring into a real structure, and the composite plus the optional cross
  recipe / wireless modules are open (see its section above).
- Overclock GUI / button sizing may still need visual verification.
- `ParallelismAcrossMultiMachineBase` has a trivial `getMaxParallelRecipes()` fallback; subclasses should override.
- Generic `wirelessModeProcessOnce()` order may differ from strict "validate before consume"; DTPF implements the strict order
  in its own processing logic.

## SpaceModule Infinity machines (latest)

- The Infinity pump, miner, assembler and four apiary tiers inherit GT5U's `TileEntityModuleBase` through
  `SpaceModuleInfinityBase<T>`.
- Always wireless (`EnableWirelessFunc=true`, `EnableWireless=true`), drawing directly from the wireless network.
- GUI parallel selector (`SpaceModuleInfinityGui`): default 1, max Integer.MAX_VALUE, synced via `wirelessParallel`.
- Power: base 1A MAX (`GTValues.V[14]`), each extra parallel +1A UXV (`GTValues.V[13]`).
- Each module applies its own duration and wireless cost before committing the task.

### Tick-batched output framework (miner)
- `SpaceModuleInfinityBase` owns a shared tick-batched output framework:
  - `batchRemainingTasks`, `batchItemOutputs`, `batchFluidOutputs`
  - `startBatchedProcessing()`, `generateOneBatchTask()`, `getMainBatchDuration()`
- A batch runs as one continuous main recipe:
  - total duration = main duration + remaining sub-outputs × 1 tick
  - each tick generates one sub-output and accumulates it
  - final `mOutputItems`/`mOutputFluids` are the accumulated total
- Shutdown is deferred until all sub-outputs finish (`shutdownRequestedDuringBatch`).
- `SpaceMiningInputs` opens each participating local or elevator hatch once per subtask. Stocking fluid hatches on
  the same grid share a snapshot per fluid and NBT. Each subtask publishes its output only after settlement.
  Failure restores local inputs and wireless EU. Unaccepted ME refunds retain source coordinates across saves
  and block new work until returned. Earlier paid outputs survive a later failed withdrawal.

### Elevator mounting
- The elevator registers each controller as a `TileEntityModuleBase` and checks `getNeededMotorTier()` before
  connecting it. GT5U calls `connect(this)`, MessTech calls `connectToElevator(this)`, and GTNL's
  `SuperSpaceElevator` on `dev-290` calls `connect()` every 20 ticks for eligible modules.
- `SpaceModuleInfinityBase#isMountedOnFormedElevator()` requires the native `isConnected()` flag. When the elevator
  passes a controller, the module also checks its live motor tier and can use shared resources. With no controller,
  the module relies on the elevator's tier check and the miner needs local computation and plasma.
- `linkElevator` requests a structure check on the first connection or a controller change. A no-argument connection
  expires after 40 module ticks without renewal (`PARENTLESS_CONNECTION_TIMEOUT`) so a motor downgrade that silently
  stops callbacks cannot keep wireless recipes running indefinitely. An explicit `disconnect()` takes effect immediately.

### Pump port status (latest)
- `SpaceModulePumpInfinity` uses the real `SpacePumpingRecipes.RECIPES`; `getRecipeMap()` returns `null` - the pump has no GT
  RecipeMap (custom map only).
- NBT saves/loads all 4 recipe sub-panels (planet/gas/parallel arrays) and the batch size.
- GUI: `SpaceModulePumpInfinityGui` with separate Parallel / Planet Type / Gas Type buttons/panels.
- `SpaceModuleInfinityBase#buildModuleStructure` uses the 1 × 5 × 2 Space Elevator slot with the controller in
  the front row, second layer from the top.
- `checkMachine` reports the linkage through `checkElevatorLinkage(errors, "V")`, telling two reasons apart:
  `machine.spacemodule.elevator_not_linked` (no elevator took the module in) and
  `machine.spacemodule.elevator_level_too_low` (with the required `MK-<level>`) when mounted but the motor tier is short.
- `checkProcessing_EM()` plans up to four slots at the start using `(planetType, gasType)`. A slot produces
  `recipe amount × parallel × batch size` in `20 × batch size` ticks. Each slot costs
  `(1A MAX + (parallel - 1) × 1A UXV) × duration`; the controller charges the sum once and skips slots it cannot
  afford or that still hold undelivered fluid. Paid and pending amounts are saved as longs. An ordinary hatch
  accepts int-sized chunks and an ME hatch can accept long quantities. Space freed in a hatch lets pending
  output drain, and only that slot waits before it can start another batch. A Tier V elevator is required.
  The GUI syncs each slot's active or pending amount as a long and shows the exact amount on hover.
  Active output tooltips use `GTUtility.appendRate` with the synced `maxProgressTime` to show per-tick,
  per-second, per-minute, per-hour and per-day production. Pending output only shows the remaining amount;
  it is not treated as a complete batch when calculating rates.
- Textures: original pump module front screen + `OVERLAY_SIDE_PUMP_MODULE` engraving.

### Miner port status (latest)
- `SpaceModuleMinerInfinity` uses the real `IGRecipeMaps.spaceMiningRecipes` pool.
- Structure: the Space Elevator module slot (see the pump section); hatches = one optional casing plus any of Input Hatch /
  Input Bus / Output Bus / Data Input hatch.
- Recipe lookup applies the native miner's two gates: `MODULE_TIER` metadata not above `getModuleTier()`, and the asteroid's
  `minDistance..maxDistance` range covering the effective distance. Constructed with `tModuleTier = 5`, so the tier gate
  passes every asteroid (the pool's `minModuleTier` values only go up to 3).
- `getAvailableDataForModule()` uses local computation when a Data Input hatch is installed. Without that hatch,
  the module needs a connected GT5U or MessTech elevator with shared computation.
- GUI: full port of the original GT5U Miner GUI - Filter (64-slot whitelist/blacklist + asteroid buttons), Calculator,
  Utility asteroid list, drone selectors, asteroid info panels, plus the wireless Parallel button and
  Distance/Overdrive/Cycle/Range/Step controls.
- Textures: original miner module front screen + `OVERLAY_SIDE_MINER_MODULE` engraving.
- `checkProcessing()`:
  - requires a Tier V elevator
  - uses the existing `getStoredInputsNoSeparation()` / `getStoredFluidsWithDualInput()` for inputs
  - filters/randomly picks a real space mining recipe by effective distance
  - supports distance cycling (`cycle/range/step`) and overdrive time/bonus modifiers
  - applies Asteroid Outpost computation/plasma discounts when the team project is finished
  - caps parallels by wireless parallel, local/parent computation, plasma and input stack sizes
  - charges `(1A MAX + (actual parallels - 1) × 1A UXV) × duration` after applying all limits. The panel sets the maximum.
    It debits the recipe and additional plasma from the same snapshots and generates weighted
    ore outputs and applies whitelist/blacklist filtering
- NBT saves/loads distance, overdrive, cycle/range/step, cycleDistance, the whitelist flag and the filter inventory.
- Remaining vs the original: full asteroid info/calculator panels and the 64-slot filter grid (GUI has a compact 8-slot
  filter).

### Space apiary modules (太空蜂箱, latest)
- `SpaceModuleApiary` + inner `MK1`..`MK4`, registered as `MT_ID + 73..76` (`MTItemList.SpaceModuleApiaryMK1..4`).
- Four tiers, one class each, re-seated on this GT5U's 16-entry `GTValues.V` (TST asks for tiers 18/25, which do not exist
  here): MK-I UEV (tier 10) 256 parallel / 16 slots / motor tier 1; MK-II UIV (12) 4096 / 32 / 2; MK-III MAX (14) 32768 / 64
  / 3; MK-IV tier 15 `Integer.MAX_VALUE` / 128 / 4.
- Structure: the Space Elevator module slot (see the pump section), hatches = one optional casing plus input bus / output bus
  / input hatch. `checkMachine` reports the linkage through `checkElevatorLinkage(errors, getNeedElevatorLevel())` (level
  `I`..`IV` per MK); mounted only while the elevator's motor tier is at least `getNeededMotorTier()`.
- `checkProcessing_EM()` runs one 100-tick cycle (`CYCLE_TICKS`): `takeBeesFromInputs()` pulls queens from the input bus into
  the free bee slots and they are **never consumed**; every occupied slot runs once through
  `MTBeeSimulator.simulate(queen, world, t)` with `t = MTBeeSimulator.voltageTierExact(getTier())`, drops multiplied by
  `getMaxParallelRecipes()` (wireless parallel capped by the module's own ceiling).
- Power is wireless only: `GTValues.V[tier] * CYCLE_TICKS * parallel` EU taken from the player's global energy map in one
  lump via `addEUToGlobalEnergyMap`, then `lEUt = 0` so the machine does not also drain its hatches.
  `validateWirelessPowerForRecipe` first; no energy hatch, no liquid DNA.
- No recipe map: `getRecipeMapImpl()` returns `null` (like TST's `TST_SpaceApiary`); the module produces from the bee slots,
  not from a pool.
- Bee slots live in the machine (`ItemStack[] beeSlots`, NBT key `beeSlots`, size 1 each) so they survive a reload.
- Structure hooks: `construct(...)` -> `buildPiece("main", stackSize, hintsOnly, 0, 1, 0)` **and**
  `survivalConstruct(stackSize, elementBudget, ISurvivalBuildEnvironment)` ->
  `survivalBuildPiece("main", stackSize, 0, 1, 0, elementBudget, env, false, true)` (the miner/pump pair). The
  `ISurvivalBuildEnvironment` variant must build for real: BlockRenderer6343 (NEI structure preview) calls it with a **fake
  player**, and neither `TileEntityModuleBase` nor GT's multiblock bases override it - `super` lands in StructureLib's
  interface default, which answers `-2` ("not supported"), leaving the preview with only the controller.
- Recipes: four Space Assembler recipes (`GTRecipes.addSpaceApiaryRecipes()`), one per tier, `specialValue(1)` (inert: the
  assembler's tier gate reads the `MODULE_TIER` metadata, which neither mod sets, so all four count as module tier 1). Each
  spends 4 stacks of 64 Industrial Apiaries + 4 stacks of 64 upgraded acceleration upgrades, 16 of that tier's Field
  Generator / Conveyor / Robot Arm / Electric Pump, 64 tier circuits, a solder fluid and Honey (doubling per tier), at
  RECIPE_UHV/UEV/UIV/UMV and 20*300*scale ticks.
  - MK-III/MK-IV pay **UU-Matter** (1000*128*scale), MK-I/MK-II **Mutated Living Solder** (16 ingots * scale, i.e. 2304 /
    4608 mB). TST fills the same `IGRecipeMaps.spaceAssemblerRecipes` pool with `SpaceApiaryT1..T4`, and MK-I/MK-II once
    spent exactly what TST's T1/T2 spend (same parts, circuit, UU-Matter, honey, EU/t, duration, only the output different),
    so one assembler matched both and took whichever came first - one mod's module unobtainable. MK-III/MK-IV never collided
    (our circuit UXV/MAX, TST's UMV/UXV). The solder is what makes MK-I/MK-II exclusive with TST's - **adding** an item or
    fluid would not, a recipe matching as soon as its inputs are present. 16 ingots doubling follows the pool's ladder (Pump
    Module MK-I 9 ingots, MK-II 32, MK-III 1 stack, `MachineRecipes:279/297/332`) and is a fraction of one GT++ solder batch
    (`RecipeLoaderGenericChem:163` yields 4 stacks + 24 ingots).
- GUI: `SpaceModuleApiaryGui extends SpaceModuleInfinityGui`. The terminal area toggles between the standard status text and
  a scrollable grid of `SlotLikeButtonWidget`s (10 per row), toggled by a button right of the panel gap.
  - The grid shows bee slots like the Mega Industrial Apiary: queens sharing species, secondary species and speed allele
    collapse into **one** button carrying their number (`MTBeeSimulator.speciesKey`, `GuiDraw.drawStandardSlotAmountText`),
    remaining capacity = the single empty button at the end. Missing entries are disabled; a disabled button collapses in
    its row and an empty row in the `ListWidget`, so no rebuild is needed.
  - One parallel knob, one bee cycle: `shouldShowCrossRecipeParallelField()` is `false`, so the cross-recipe parallel field
    is hidden.
  - `createButtonColumn` is overridden to drop the controller slot the shared space-module GUI adds: it takes anything,
    nothing reads it, and it was the only shift-click target - a shift-clicked queen landed there, not in a bee slot.
  - Shift-click goes to an invisible one-item **queen buffer** slot (`ItemSlotSH` over a 1-slot `ItemStackHandler`,
    `singletonSlotGroup(SlotGroup.STORAGE_SLOT_PRIO)`, filter = queen and a free bee slot). MUI2 finds transfer targets
    through the slot group, so no widget; its change listener moves what it receives into the first free bee slot.
  - Slot contents: one `GenericListSyncHandler<ItemStack>` over the machine's array (null-safe item serialization, change
    listener invalidating the aggregation); every edit travels as one encoded integer (`apiaryBeeClick`, `allowC2S`) handled
    on the server - `((slot + 2) << 4) | button | shift`, `slot = -1` meaning the empty entry (server resolves it to its
    first free slot). Click = queen to cursor, shift-click = to player inventory, held queen swaps, right-click = single
    queen (filling continues into the following empty slots), middle-click = creative pick.
- Liquid DNA intentionally not used, unlike TST's optional `SpaceApiaryCycleTime` addition.
- Forestry is a hard dependency (`implementation(gtnhDev("ForestryMC"))` in `dependencies.gradle`); simulations go through
  `forestry.api.apiculture.BeeManager`.

## Space Elevator (MTSpaceElevator)

- `MTSpaceElevator` is a **copy** of GT5U's `gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator` logic,
  re-seated on `TTMultiblockBase` instead of subclassing it, so the structure, the module limit and the GUI belong to
  MessTech while GT5U's own elevator stays untouched.
  - Why not subclass: `TileEntitySpaceElevator.addUIWidgets` creates the "extended structure" toggle and the GTNH
    contributor button, and Java cannot skip a single superclass method (no `super.super`). With the copy,
    `super.addUIWidgets` is `TTMultiblockBase`'s panel and the GUI is written here - no mixin involved.
- Structure: the structure printer's **transposed** scan, registered through `transpose(...)`, 95 x 122 x 78, one
  piece, offsets `(50, 106, 37)`. Letters: A/B/C = `gt.blockcasingsSE` 0/1/2, D = `gt.blockcasingsSEMotor` (tiered by
  `GTStructureChannels.SE_MOTOR.use(ofBlocksTiered(...))` + `ElevatorUtil.motorTierConverter/getMotorTiers`), E =
  Neutronium frame, F = `gt.blockcasingsDyson` 9, G = energy/computation hatch ring, H = module bay skeleton cells,
  I = module controllers, J = Space Elevator Cable (113 blocks).
  - 64 `I` cells, each the controller cell of a standard 1 x 5 x 2 module bay with its 9 `H` cells next to it; `H`
    accepts any module hatch (ignored by the elevator) or the base casing, like GT5U's `M` slots.
- Module limit: `MODULE_SLOTS_BY_MOTOR_TIER = {12, 24, 36, 48, 64}` replaces GT's `{6, 12, 15, 18, 24}`, checked in
  `checkMachine` against `mProjectModuleHatches.size()`; error key `machine.mtspaceelevator.module_limit`.
- `G` = `HatchElement.Energy` + `TTMultiblockBase.HatchElement.EnergyMulti` + `TTMultiblockBase.HatchElement.InputData`.
  On a TT machine the real exotic energy hatch is the TT multi-amp hatch; GT's `HatchElement.ExoticEnergy` would only
  fill `mExoticEnergyHatches`, which TT's power loop never drains. The GT `HatchElement` name is written fully
  qualified because `TTMultiblockBase.HatchElement` is an inherited member type and shadows the import.
- GUI: own `drawTexts` (structure status, `modules N / capacity`, motor tier) and own `addUIWidgets` = TT base panel +
  Galacticraft travel button only. No extension toggle, no contributor window.
- Shape size: 122 layers split into four `shapeChunkN()` methods (~17 KB bytecode each) because one method cannot hold
  the whole literal (JVM 64 KB method limit); `<clinit>` only concatenates the chunks (~87 bytes). The compiled
  structure has 41,798 structure-map entries and 192 navigation chars - far inside StructureLib's limits.
- `MTSpaceElevator#linkProjectModule` passes the controller to MessTech modules via `connectToElevator(this)`.
  GT5U modules receive `connect()`. GT5U 5.09.54.264's native `TileEntityModuleMiner#checkProcessing_EM` returns
  `no_plasma` when its GT5U parent is absent. The MessTech miner supports local inputs as described above.
- Registration: `MTItemList.MTSpaceElevator`, `MT_ID + 38`, lang `machine.mtspaceelevator.*`. No crafting recipe yet
  (GT5U's own elevator recipe still makes the GT machine).

## Mess Food (混乱大杂烩)

- Item: `com.MessTech.common.item.ItemMessFood`, registered as `MessFood` in `MTItems`, texture
  `assets/messtech/textures/items/food.png`.
- NBT key `Ingredients` stores the ordered ingredient list (one `ItemStack` with stack size 1 per entry), also the food's
  identity.
- Recipe: `com.MessTech.common.recipe.RecipeMessFood`, a custom `IRecipe` registered in `CommonProxy.init()`.
  Forge's `RecipeSorter` places it after `minecraft:shapeless` and `forge:shapelessore`. Its sorting size is 0 so
  fixed-size food recipes match first. It accepts 2-9 distinct AppleCore foods (item + damage + NBT) anywhere in the
  grid and records them in crafting slot order (top-left -> bottom-right). Mess Food itself is excluded.
- Hunger = sum of the ingredients' AppleCore hunger values; saturation = sum of their saturation increments, converted back
  into a `FoodValues` modifier, via AppleCore `IEdible#getFoodValues` plus `func_150905_g`/`func_150906_h` overrides.
- Display name: localized base name plus `(ingredient1,ingredient2,...)`, e.g. `Mess Food(apple,bread)` /
  `混乱大杂烩(苹果,面包)`. Key `item.messtech.messFood.display=%s(%s)`, so Spice of Life's journal tells every variant apart.
- Tooltip: ingredient names one per line, in crafting order.
- Spice of Life compat (late mixins, only when `SpiceOfLife` is loaded):
  - `MixinFoodEaten` adds the NBT tag to `FoodEaten.equals`/`hashCode` for Mess Foods only.
  - `MixinFoodHistory` redirects `ItemStack.isItemEqual` to `MessFoodHelper.sameFoodIdentity` in `getFoodCountForFoodGroup`,
    `containsFoodOrItsFoodGroups` and `getTotalFoodValuesForFoodGroup`.
  - Result: every ordered combination gets its own journal entry, diminishing-returns counter and extra-heart milestone.
- `AppleCore` is a required mod dependency (`required-after:AppleCore`).
- Dev smoke test (temporary, already removed): NBT round trip, order sensitivity, hunger/saturation sums, 2-9 food recipe
  matching, identity/hash consistency.

## A Piggy + MTDynamicItemHelper (dynamic items)

- `com.MessTech.common.items.MTItemPiggy` (`MTItems`, tab `tabMisc`): 7 damage variants, icons `pigs/pig` under
  `textures/items`.
- `com.MessTech.common.util.MTDynamicItemHelper`: one item, look (icon + renderer) from `ItemStack#getItemDamage()`, so
  no renderer class per item.
  - `Effect` enum, ordinal == damage value: `NONE` (plain pig), `TRANSCENDENT_METAL`, `INFINITY`, `MAGMATTER`,
    `ETERNITY`, `UNIVERSIUM`, `SIX_PHASED_COPPER`; `NONE` = index 0, fallback for out-of-range damage (old worlds,
    `/give` with a random meta).
  - `registerIcons(register, basePath)` -> `<basePath><iconSuffix>` per effect (`pigs/pig` + `TranscendentMetal` =
    `textures/items/pigs/pigTranscendentMetal.png`).
  - **No `items/` in icon names**: `TextureMap` resolves `basePath/<name>.png`, `basePath` = `textures/items` (the
    `textures/items-atlas` log line), so `items/pigs/pig` = `textures/items/items/pigs/pig.png`; same for
    `textures/blocks`, cf. `MTFuelRod` (`messtech:FuelRod/...`). Wrong path: silent - 1.7.10 commented out the "using
    missing texture" error (`TextureMap` line 189), only FML's `trackMissingTexture` is fed (checker board, empty log).
    `registerIcons` therefore checks icons via `IResourceManager.getResource` (no `resourceExists` in 1.7.10) and logs.
  - `registerItemRenderer(item)`: one shared `IItemRenderer`; `getEffect`/`setEffect`/`cycleEffect` server safe, icon +
    renderer code `@SideOnly(Side.CLIENT)`.
  - `Style` = drawing code, a copy of the matching GT5U renderer:
    - `TUMBLE` (`TranscendentMetalRenderer`): tumbled about (0.3, 0.5, 0.2), 3.5 degrees per client tick, angle from
      `GTMod.clientProxy().getAnimationRenderTicks()`.
    - `HALO_PULSE` (`InfinityRenderer`): inventory only, as GT5U - `Textures.ItemIcons.HALO` behind the icon plus a
      gaussian 60% alpha copy; Infinity/Eternity/MagMatter use it.
    - `UNIVERSIUM` (`UniversiumRenderer`): icon, then gtnhlib's `UniversiumShader` star field
      (`setRenderInInventory()` in the GUI, `GL_EQUAL` depth + `GL20.glUseProgram` restore outside); it writes its own
      colour where the icon is opaque, keeping only its alpha
      (`gl_FragColor = vec4(col * shade, mask.a * opacity)` in `universium.frag`) - a window into the sky, *everything*
      the sprite draws behind the stars.
    - `GLITCH` (`GlitchEffectRenderer`): red/cyan ghosts, 10 ms frames, glitching on frames 0-40 of every 200.
  - `registerUniversiumOverlay(item, register, basePath)`: registers `<basePath>UniversiumFace`
    (`pigs/pigUniversiumFace.png`), remembers it per item, `UNIVERSIUM` draws it third (after
    `UniversiumShader.clear()`/`unbind()`) in front of the sky. *Untinted* art only (sky is dark); no overlay =
    unchanged; client only at both ends, hence the client-only inner class.
  - Overlay = **features only**: eyes, snout + nostrils, own ears, pixel for pixel from the plain sprite, rest
    transparent so the stars paint the body (a skin patch reads as a sticker). Ears (pink crescent 3..5, 7..12; pink
    ring 14..18, 11..15) too: the shader keeps only alpha, they would be swallowed.
  - Eyes: the sky's `bgColor = (0.10, 0.225 +- 0.075, 0.30 +- 0.05)` is as bright as the near black eye (luma 0.17), so
    a dark dot vanishes; 2x2 pupils kept, a pale rim (`#cfe4f2` at alpha 190) around each, readable over star or
    background through the pulse.
  - GT5U accessibility switches honoured: `Client.render.renderTransMetalFancy`, `renderInfinityFancy`,
    `renderUniversiumFancy`, `renderGlitchFancy` -> plain icon.
- Shift + right click cycles: damage value both sides, oink server side (heard once), chat line client side.
- Right click throws without consuming - hence **one** per stack (pet and hat, not ammunition); projectile
  `MTEntityPiggy`, effect in the thrown stack's damage value.
- **Helmet slot**: `MTItemPiggy#isValidArmor` true for armor type `0`, the hook `ContainerPlayer.SlotArmor#isItemValid`
  asks (`Item#isValidArmor`: 0 helmet, 1 chest, 2 legs, 3 boots - *not* `InventoryPlayer#armorItemInSlot`, helmet = 3);
  without it only armour, pumpkins and skulls fit.
- Worn: `common/entity/MTPiggyHatRenderer` (client only, `ClientProxy.preInit`). 1.7.10 has no plain head-item renderer
  (`RenderPlayer#renderEquippedItems`: `ItemBlock` blocks and skulls only), so it hangs on
  `RenderPlayerEvent.Specials.Post` (end of that method, **inside the player model**): `inventory.armorItemInSlot(3)` ->
  `event.renderer.modelBipedMain.bipedHead.postRender(0.0625F)` (head pose included), 8 px up (half a block, head box
  height), `SCALE / 0.9375` -> `SCALE = 0.5` blocks tall. Crouch, riding, death pose, the `0.125` sneak drop: free;
  sleeping/dead/invisible skipped.
- Space facts: `RendererLivingEntity#doRender` flips the model (`glScalef(-1, -1, 1)`) first: **`-Y` up, face along
  `-Z`, one unit = a sixteenth of the model** (`postRender`'s `0.0625`); `RenderPlayer#preRenderCallback` scales
  `0.9375`, divided back out (`SCALE` in blocks); `bipedHead` turns about the **neck**, head box growing 8 px up. With
  the half block of `HEAD_HEIGHT` the feet land where pumpkin and skull are built around,
  `(24 + 8) / 16 * 0.9375 + 0.9375 / 128 = 1.8823` blocks above the feet (one pixel lower crouching).
- `MTDynamicItemHelper#renderOnHead(wearer, stack)`: `Item#getIcon(stack, 0)` on the origin of the hat matrix, facing
  `-Z` (player in front sees the face); mirrored X and the turn into the facing direction cancel, so the texture is not
  mirrored. Effect style on top:
  - `TUMBLE`: 3.5 degrees per client tick from `getAnimationRenderTicks()` about `(0.3, -0.5, -0.2)` - the mirrored copy
    of GT5U's `(0.3, 0.5, 0.2)`, model space having Y and Z flipped - about the sprite centre.
  - `UNIVERSIUM` in three passes: sprite, cosmic shader over the same geometry at depth `GL_EQUAL` (stars on the sprite,
    not the head), then `pigUniversiumFace` in front of the sky.
  - `HALO_PULSE`/`GLITCH` stay plain (GT5U draws those in the inventory only; Infinity/MagMatter/Eternity strips animate
    themselves); fancy switches apply (`isFancyEnabled`).
  - Helper binds the items atlas, culling off for the single quad, `GL_ENABLE_BIT` pushed/popped.
- **A Transcendent Metal pig tumbles the wearer.** `MTPiggyHatRenderer` also watches `RenderPlayerEvent.Pre`/`Post`
  (wrapping `RenderPlayer#doRender`), turning the model by the same `MTDynamicItemHelper#tumbleAngle()` about
  `(0.3, 0.5, 0.2)`. Pivot = body middle: at `Pre` the matrix is the camera's, so the origin is the interpolated entity
  position (`lastTickPos + (pos - lastTickPos) * partialTicks` minus `RenderManager.renderPosX/Y/Z`, minus
  `Entity.yOffset` as `RenderPlayer#doRender` drops it), lifted by `TUMBLE_PIVOT_Y = 0.9` (half of 1.8 blocks).
  - Push/pop are a pair: `Pre` is `@Cancelable`, `Post` only posted for an uncancelled `Pre`; `Pre` at
    `EventPriority.LOWEST` (all handlers done, a cancel visible), `onRenderWorldLast` pops a leftover push at the end of
    the world render - no leak.
  - The pig keeps its own tumble, so the two compose; pinning it to the head would mean dropping the transform in
    `MTDynamicItemHelper#renderOnHead`. Client-side switch `Config.general.PIGGY_TUMBLES_WEARER` (on).
- Textures `assets/messtech/textures/items/pigs/pig*.png` from the GT5U material icons
  (`assets/gregtech/textures/items/materialicons/...`): in-painted to full coverage, tinted with the material colour,
  multiplied by the pig's shading plus a fake top/bottom bevel.
  - Frames: `pigInfinity` 18, `pigMagMatter` 8, `pigEternity` 20, `.mcmeta` `{"animation":{"frametime":1}}`; `pig`,
    `pigTranscendentMetal`, `pigUniversium`, `pigSixPhasedCopper` single (animated atlas sprites work in 1.7.10).
  - Pattern normalised over the whole strip, never per frame: per frame cancels motion (it flattened MagMatter, grey
    pattern keeping its mean brightness); MagMatter `pattern_weight = 1.0`.
  - MagMatter (look = grain): `pattern_tile = 2` walks the 16x16 icon across the 32x32 pig 1:1 and mirrored (second copy
    backwards, no seam) - speckle density up (mean neighbour difference 12.4 -> 22.3, "edges" 27% -> 47%), face legible,
    about 5% darker; others keep tile 1 with smoothing, PNGs byte identical.
  - `pig.png` from the hero render `tmp/pig_hero.png` (eyes 2x2, nostrils 1x2, symmetric); `pigUniversiumFace.png` is
    the plain pig's face (eyes, snout, nostrils) in a feathered superellipse the shader cannot paint over, so the pig is
    not a hole into space: eyes upper right, snout lower left, 2 px smoothstep fade, full alpha there
    (`tmp/piggen/universium_face_preview.png`; GPU needed for the real shader).
- Other items reuse the look via `registerIcons` + `registerItemRenderer` plus `item.<unlocalized>.<effect>.name` and
  `messtech.itemEffect.<effect>` lang entries.
- Renderers are copies, so GT5U's GL state leaks are kept on purpose (halo layer leaves depth/alpha test disabled for the
  item pass, like `InfinityRenderer`).

### The thrown piggy

- `com.MessTech.common.entity.MTEntityPiggy`, a plain `EntityThrowable`: `CommonProxy.preInit` registers it
  (`MTEntityPiggy.register()`, entity id 0, tracking 64 / update 10, velocity updates on), `ClientProxy.preInit` gives it
  `com.MessTech.common.entity.MTRenderPiggy`; `EntityRegistry.registerModEntity` needs the mod object, hence
  `MessTech.instance`.
- Plain right click throws one (one item consumed, not creative), shift + right click cycles the look; effect (damage
  value) in data watcher id 20 and NBT (`Effect`), so the client projectile draws the held icon.
- Impact vanilla style: server `setEntityState(this, 3)`, every client spawns heart puff and oink; the renderer draws the
  effect icon as a billboard (`TextureMap.locationItemsTexture`, so animated effects animate), scaled to 0.6, spinning 24
  degrees per tick around the view axis.
- `MTKillBase` (`common/util`): the shared "true kill" ladder (every protection gives up elsewhere), one branch per weapon
  (`MTPiggyKill` piggy, `MTBowKill` Voidstar Piercer). A branch says only how its kills read (death message key, "could
  not kill" line, into the base constructor) and whom it refuses (`accepts`, bow only); the ladder is branch-less,
  `kill()` `final`, each branch a singleton (`MTPiggyKill.INSTANCE.kill(...)`).
  `MessTech.MT_LOG.debug("[Piggy] true kill of ... needed step N")` names the step and branch ("Piggy", "Bow").
  1. `attackEntityFrom` with exactly `Float.MAX_VALUE`, type `"infinity"`, `setDamageIsAbsolute()`, **neither** armour
     piercing **nor** creative mode: set based immunity skips every other type, and shielded armour sets escalate on
     exactly that amount through their internal `ADMIN_KILL` source (their death handler skips it) - how those mods keep
     `/kill`. Plain matters: the bypass/creative flags make their adjuster double it instead, and *indirect* keeps an
     Infinity Sword in the thrower's hand from fixing it at 300 - cost: the piggy's credit, no loot. Do not "fix" the
     `EntityDamageSourceIndirect` argument order.
  2. Same with `setDamageBypassesArmor().setDamageAllowedInCreativeMode()`: creative mode
     (`EntityPlayer.attackEntityFrom` needs `canHarmInCreative()`, MC source line 1110) and source filters.
  3. Same plus `setFireDamage()`, `FIRE_ATTEMPTS` (6) times, each as a hit and, if refused, a forced death. Some gates
     open for one kind of hit: Witchery's vampire (`CreatureUtil.checkForVampireDeath`) dies to fire, sunlight, the void,
     a wall, refuses every sword, and `ItemVampireClothes.isFlameProtectionActive` *rolls* (one in four); Avaritia's
     infinity sword lands it the same way (`setHealth(0)` +
     `onDeath(new EntityDamageSource("infinity", player).setFireDamage())`, `ItemSwordInfinity.hitEntity`). Hit first
     keeps the vanilla path (hurt animation, knockback, `recentlyHit`); the forced death reaches a target already at zero
     health, where `attackEntityFrom` returns at once.
  4. `setHealth(0)` + `onDeath(source)` by hand, no `attackEntityFrom`: entity level invulnerability, damage caps and
     custom overrides cannot intercept it; same call GT5U uses in `EIGSeedBucket`.
  5. Alive players: everything carried is taken (armour + main inventory + optional bauble inventory, looked up
     reflectively) and the player hit again - set based immunity gone (set incomplete), item based "second life" gone.
     Slots cleared directly, stacks spawned as `EntityItem`s with a 40 tick pickup delay (a vanilla toss can be handed
     back by the item's own handler); through the bauble inventory its "on unequipped" hook also runs.
  6. Players: three more death events, counting down single use protection.
  7. Everything else: `setDead()` + `World#removeEntity` after resolving `EntityDragonPart#entityDragonObj` - the boss,
     not the part.
  - **The thrower is not exempt** (`target == thrower` used to return early): a piggy thrown straight up that lands on
    you kills you - the point of the item. Vanilla `EntityThrowable` shields the thrower five ticks in air
    (`entity1 != getThrower() || ticksInAir >= 5`, MC `EntityThrowable.onUpdate` line 196), so one at your feet is safe.
  - **A death counts only when the death path ran.** `MTKillBase.init()` (from `CommonProxy.preInit`) subscribes to
    `LivingDeathEvent` at `EventPriority.LOWEST` with `receiveCanceled = true` (final cancel state) and records only
    uncancelled deaths; a canceled post *removes* the record. Player death posts several times (`EntityPlayerMP.onDeath`
    -> `EntityPlayer.onDeath` -> `EntityLivingBase.onDeath`, innermost decides) and a per-post roll (vampire flame
    protection) would leave a "half dead" record - so record, not health: `EntityLivingBase.onDeath` can be refused
    (Witchery, unless `CreatureUtil.checkForVampireDeath` agrees) and a gate can leave a walking entity at zero health
    (`EntityVampire` restores `1.0F` and returns), which made step 1 "succeed" on a walking vampire. Trusted only while
    health agrees, so a respawned player or revived mob is a target again and nothing is killed twice.
  - **NaN repaired after every step.** `Float.MAX_VALUE` overflows to infinity in
    `EntityLivingBase.applyArmorCalculations` (MC source line 1192: `damage * (25 - armour)`), and of the two absorption
    values of `damageEntity` (lines 1266-1274) the first is `absorption - (infinity - infinity)` = NaN; `Math.max(NaN, 0)`
    is NaN, so the next hit makes `health - NaN` a NaN health which `MathHelper.clamp_float` passes through - then
    `health <= 0` is false forever, no death check fires, the bar just looks empty. `MTKillBase.repair` drops NaN (or
    infinite) absorption and NaN health to zero after every hit, every forced death and before removal (the reported
    "0 health, `HealF` NaN"). If every step fails: `messtech.piggy.kill.failed` in chat.
  - **The piggy announces the kill.** The damage *type* cannot change (step 1: only `infinity` passes the armour sets)
    and `DamageSource#func_151519_b` builds `death.attack.<type>`, so the piggy would read as `death.attack.infinity` -
    the key Avaritia's `DamageSourceInfinitySword` uses - and translating it would relabel every infinity sword kill.
    The *message* is replaced instead: the nested `TrueKillDamageSource` of `MTKillBase` overrides `func_151519_b` with
    `death.attack.messtech.piggy`. Victim `%1$s`, piggy `%2$s`; shipped `%1$s被猪猪创飞了` (zh_CN) and
    `%1$s was knocked flying by a Piggy` (en_US). A `ChatComponentTranslation` is translated on the *clients*
    (`EntityPlayerMP.onDeath` -> `ServerConfigurationManager#sendChatMsg`), so a client without the key reads the raw
    key - hence both `.lang` files.
  - **A forced death leaves the piggy the cause.** `forceDeath` runs `setHealth(0)` + `onDeath` without
    `EntityLivingBase.damageEntity`, which fills the combat tracker (`CombatTracker#func_151521_b` uses the *last* hit),
    so it writes the piggy in by hand (`func_94547_a`) first; otherwise targets that only die there are announced with
    somebody else's hit or `death.attack.generic`.
  - `tmp/mtkill` harness: the shipped ladder against mirrors of `build/rfg/minecraft-src` and the Witchery halves
    (`EntityVampire.onDeath` + `GenericEvents.onLivingDeath`), asserting those bugs and the old steps, chat side too
    (`ChatComponentTranslation`, `StatCollector`, `CombatTracker`). Stale and not ported: still names `MTTrueKill` and
    calls the ladder statically (`MTPiggyKill.INSTANCE.kill(...)` / `MTBowKill.INSTANCE.kill(...)`), `tools/**` on
    request. Command:
    `javac -d tmp/mtkill/out -sourcepath tmp/mtkill/stubs src/main/java/com/MessTech/common/util/MTTrueKill.java tmp/mtkill/*.java`
    then `java -cp tmp/mtkill/out MTKillHarness`.

## The "PigTech" text animation (`MTPigTechText` / `MTPigTech`)

- `MTPigTechText` (`common/util`) renders the animation of a string, `MTPigTech` puts it on an item tooltip;
  `ClientProxy.preInit` calls `MTPigTech.pigRegisterOn(new ItemStack(MTItems.piggy, 1, OreDictionary.WILDCARD_VALUE))`,
  the wildcard damage covering all seven variants.
- Reads like MessTech's: static "Add by:" prefix (`messTech.addBy`, the lang key `AuthorDynamic` uses) then the animated
  name. `MTPigTechText.frame(prefix, text, millis)` copies the prefix into every frame verbatim (byte for byte
  identical, never animates) and puts `PREFIX_SEPARATOR` (one space) in front of the animated band; the word comes from
  `messtech.pigTech`, so the translation changes what is animated. `pigRegisterOn` is the "PigRegisterOn" entry point and
  adds **only** that line - unlike `AuthorDynamic.registerOn`, no author line.
- Mechanism: gtnhlib's `AnimatedTooltipHandler` keeps one `Supplier<String>` per `ItemStack`, re-evaluated once per
  frame; the animation *is* the returned string - no renderer, no per frame state.
- A tooltip line, and why it looks like this:
  - Glyph by glyph at fixed height: no vertical motion, no glyph scaling. **Spaces are the only size control** - letter
    gaps open (stretch) and close (squash), the word travels sideways one space (charge).
  - Same glyphs and space count in every frame, so the width never changes: box cannot pump, word cannot leave its frame.
    Band `letters - 1 + 2` spaces wide, `MIN_MARGIN` (one space) each side in *every* frame, so the gap after the prefix
    stays over two spaces (~8 px); the empty room right of the word is that reservation, which stretch and charge fill.
  - `§l` (impacts) and `§o` (leaning into the charge) do not change the advance; a **colour code clears bold and
    italic**, so style codes come after each letter's colour code.
  - **Single line**: no ground bar, no second tooltip line. A jump needs a vertical axis, so take off and landing are
    told by squash and stretch, the ear twitch and the impact flash - ears `^` (top font row), snout puffs `.` (bottom
    row).
  - ASCII glyphs only: `ascii.png` is CP437, so `°` would render as a shade block, while `^ .` look the same in both
    built-in fonts.
  - Anything that must appear and disappear keeps its slot and is painted `§0` (invisible on the dark background,
    constant width).
- Timeline (2 s, seamless): wind up 0.00-0.40 (two side swings, an impatient shiver, then loaded), charge and impact
  0.40-0.70 (lunge and stretch, the two snout puffs, then jam shut with a white flash on the wall), recoil and jump
  0.70-1.10 (spring back, ear twitches), landing 1.10-1.40 (squash, two bounces, white flash), settle 1.40-2.00 (one slow
  breath). Last frame is exactly frame 0, so the loop never jumps; every beat is a `curve(...)` or `pulse(...)` keyframe,
  so timing is retuned in one place.
- Colour band steps every 100 ms through a four entry pink/white/gold/white palette; 2000 / 100 = 20 steps, which the
  palette divides, so colours line up when the loop restarts.
- `MTPigTechText` deliberately has no Minecraft imports: `tmp/pigtext/PigTechFrames.java` compiles it with `javac` and
  checks single line, static prefix, loop, constant layout, reserved margins, travel limit and every phase against the
  real strings (22866 checks, no game needed).

### The "ModuleProject" tooltip animation (`MTModuleProjectText` / `MTModuleProjectTextRenderer`)

- The modular machine look: the word is a rack of modules of `MODULE_SIZE` (3) characters ("Mod|ula|rPr|ojc|et"). One
  1.6 s loop powers it up - the scan walks the rack module by module (`POWER_UP_MS` 900 ms), the rack flashes white twice
  at full load (`FLASH_MS` 250 ms), is held (`HOLD_MS` 150 ms), then goes dark left to right (`POWER_DOWN_MS` 300 ms).
  Dark module `§8§l`, loaded `§3§l` with a data flicker up to `§b§l`, module under the scan `§b§l`, flash `§f§l`; bold
  and colour codes never move the advance, so the width is constant.
- Nothing is stored: `lit(millis)` (fraction powered), `head(millis, modules)` (module being loaded, -1 while parked) and
  `flashing(millis)` are pure functions of the clock, so the renderer computes the exact phase of the frame the tooltip
  was drawn with - chips and letters cannot drift apart.
- `MTModuleProjectTextRenderer` (client only, registered in `MTAnimatedTooltipHandler#init`) draws the hardware around the
  letters, it does not replace them (`replacesText()` stays false): a chip row two pixels below the glyphs, one chip per
  module, lit with the letters and a brighter packet on the loading module; a scan line with a trailing tail; a bracket at
  either end of the word. `Gui#drawRect` is protected, so the rects go through a small `Gui` subclass, the trick
  `MTAnimatedTooltipHandler`'s box uses.
- Only the word is decorated: the line is `添加模组: <word>`, so the renderer measures the translated `messTech.addBy`
  plus `MTPigTechText.PREFIX_SEPARATOR` and starts its chips at the first glyph of the word; a line without the prefix is
  decorated whole.
- **Every width comes from the font, never a hand sum of `getCharWidth`.** A bold character advances one pixel further
  than its glyph width (`FontRenderer#renderStringAtPos` adds the bold copy, `++f`; `#getStringWidth` the same with
  `if (flag && k > 0) ++i`) and the animation draws *every* character bold, so a hand summed word is one pixel per
  character short - on a 13 character word the right bracket landed two glyphs inside it, at the `e` of `Project`.
  `moduleEdges` therefore measures drawn substrings (formatting codes included, which makes the font count the bold
  advance) and `rawIndex` maps a visible index onto the drawn line, so chips and brackets share the glyphs' geometry.
- Brand line of `MTHugeChemicalReactor`, registered with `AuthorDynamic.registerAddon(MODULE_PROJECT, ...)` (the add-on
  line, no author line); the word comes from `messtech.moduleProject`, so a resource pack can rename it.

## Animated tooltips with a renderer (`MTAnimatedTooltipHandler` / `MTTextAnimation`)

- gtnhlib's `AnimatedTooltipHandler` only adds **strings**: registry `ItemStack -> Supplier<String>`, the animation *is*
  the string. An effect that has to touch the letters - rotate, darken, blend - has nowhere to run, so MessTech has its
  own `MTAnimatedTooltipHandler` (`common/util`): same shape (`addItemTooltip(stack, line)`, once per frame, split on
  `'\n'`), one animation per line, the handler `AuthorDynamic` writes through. `MTPigTech` keeps gtnhlib's handler; both
  add lines in `ItemTooltipEvent`, so they coexist.
- The split: `MTTextAnimation` is the **common** half ("what does the line look like this frame"), so the machine loader
  registers animated lines on the server too; `MTTextRenderer` is the **client** half, the drawing.
  `registerRenderer(animation, renderer)` pairs them client-side, `init()` (from `ClientProxy.preInit`) registers the
  built-in pair and the event handler. An animation without a renderer is pure formatting, which is what `MTPigTechText`
  is.
- **The client half must not live in the static initializer.** `SideTransformer`
  (`cpw.mods.fml.common.asm.transformers.SideTransformer#transform`, field loop 53-65, method loop 66-78) deletes every
  `@SideOnly(Side.CLIENT)` **field and method** on a dedicated server but never `<clinit>` (no annotation): a client-only
  field *with an initializer* keeps its `putstatic` in the initializer of a class common code loads, and the server dies
  on the POSTINITIALIZATION -> AVAILABLE transition with `NoSuchFieldError: RENDERERS` in
  `MTAnimatedTooltipHandler.<clinit>`. Hence `renderers()` / `background()` build map and box on first use; the nested
  `Background` class would also be loaded by `<clinit>` and rejected by the side check
  (`Attempted to load class ... for invalid side`). Lazy client-only state in client-only methods is safe: the two entry
  points common code uses, `addItemTooltip` and `addAnimatedText`, never touch it.
- Drawing: a stack with a *rendered* animation has its tooltip taken over via gtnhlib's
  `RenderTooltipEvent#alternativeRenderer`; the vanilla box is redrawn (nine `drawGradientRect`s, then
  `font.drawStringWithShadow` per line) and each line's renderer called. `replacesText()` means the renderer draws the line
  itself and the font copy is skipped, so an effect can turn the letters instead of drawing over them. NEI posts the same
  event (`RenderTooltipEventHelper`, NEI 2.7.8-GTNH and newer), so it works in the inventory and NEI panels. A stack
  without a rendered line is left alone, an existing `alternativeRenderer` is never fought over, and NEI's paging for
  taller-than-screen tooltips is not reproduced (vanilla layout).
- Which renderer a line gets follows **visible text**, not index: NEI inserts its second display name at index 1, so
  positions move. `MTTextAnimation.visibleText` strips the `§x` pairs and the entry with the same visible text wins -
  also immune to colour codes a supplier such as `author_czqwq()` brings along.
- `AuthorDynamic.register(animation, author, stack)` is the entry point (arg order: animation, author text, stack),
  `register(animation, stack)` for the default name: it animates the *visible* text of the author supplier with
  `animation.frame(...)` and adds the line plus the usual animated "Add by: MessTech" line. `registerOn(...)` is
  behaviourally unchanged, same handler, no animation.
- `TRANSCENDENT_METAL`, the built-in rendered animation (GT5U's Transcendent Metal look worn by a whole line):
  - `MTTranscendentMetalText.frame` recolours every character with a dark grey / grey / white / grey band advancing one
    character per 90 ms, so the letters read as polished metal before anything moves.
  - `MTTranscendentMetalTextRenderer` **replaces** the line and draws it itself, turned about its own centre by GT5U's
    transform - `glRotatef(angle, 0.3, 0.5, 0.2)`, `angle = getAnimationRenderTicks() * 3.5 % 360` - so the word turns
    like a Transcendent Metal item lying next to it. The turning copy is the only copy (a still line under a turning one
    shows both). The metal is the frame's band with the font's shadow plus the same glyphs one pixel along with additive
    blending - the glint of the turned plate.
  - One way round, continuously: no folding, no bounce, no reset at a quarter turn. The plate is edge-on (invisible) once
    per revolution, exactly like the item, and the line swings with it (a long word tips out of its tooltip row at times,
    as the item's quad leaves its slot).
  - `MTTranscendentMetalText.showsBack` is the flat plate's substitute for an item's back face: while the plate faces away
    the letters are mirrored back (`glScalef(-1, 1, 1)`), so they read the same way on both sides. With the oblique axis
    the z part of the normal is `cos(a) + z^2 / (x^2 + y^2 + z^2) * (1 - cos(a))`, so the switch lands where that is zero
    - the edge-on pose, where the flip cannot be seen.
- Verification: per repo rule `gradlew compileJava`; `tools/textanim` is stale since the version it tests was replaced -
  do not run it as is.
- The bigger version this repo deliberately does not take: render at the **font** level (inline marker, `FontRenderer`
  mixin, glyph masks, GLSL, marker stripped again wherever text is measured, wrapped or typed - chat, text fields, NEI
  search fields, Angelica-style batched font renderers). It shows up outside tooltips too, but needs a mixin into every
  font consumer. This repo keeps the smaller shape: an effect is a registered renderer, animation data common, drawing
  client-only.

## Chaos Matter (混乱物质) material and the stacked-renderer look
- `MaterialBuilder` registers a normal GT material of MessTech's own (no copy of GT's pools), so GT generates the items:
  `gt.metaitem.01` carries `ingotChaosMatter`, dusts, plates, gears and ore dictionary entries - `MetaGeneratedItemX32`
  walks `GregTechAPI.sGeneratedMaterials` and honours the METAL/DUST/GEAR bits the builder sets.
- **Timing is the trick**: GT runs `Materials.init()` in its own preInit (`GTMod.java:343`, before this mod's) and
  `IMaterialHandler#onMaterialsInit` is only called from inside it (`Materials.java:1576`, after
  `MaterialsIDMap#register()` set every `mMetaItemSubID`, before `initMaterialProperties()` freezes the list) - so
  `MTChaosMatter.register()` runs from the `@Mod` constructor.
- **The id, room left for GT**: `MaterialsIDMap` is GT's hardcoded 0..999 table with no free-id API;
  `fillGeneratedMaterialsMap()` throws on a duplicate. `findFreeId()` reads the taken ids
  (`Materials.getMaterialsMap()` -> `mMetaItemSubID`), takes the widest unused run in `100..949` (top = GT's newest
  materials, Infinity/SpaceTime/Halkonites), needs 8 free in a row, and picks its **middle** so GT keeps equal room on
  both sides; run and counts logged.
- **Textures live here**: `TextureSet` hardcodes `Mods.GregTech.resourceDomain`, so `chaosTextureSet()` rewrites the
  (public, element-mutable) `mTextures` with `Textures.ItemIcons/BlockIcons.textureSet("messtech", "chaos", ...)`
  containers. 16x16 icons (grey base, messy multi-colour speckles = every alloy and element at once) in
  `assets/messtech/textures/items/materialicons/chaos/`; a missing file falls back to GT's global `NONE` set, `VOID`
  slots keep GT's void icon. Metal *blocks* use `Textures.BlockIcons.STORAGE_BLOCKS*`: no block art.
- **Several GT renderers at once** (`MTChaosMatterRenderer`, on `Materials.renderer` from the client proxy like
  `Materials.initClient()`), four kinds combined differently:
  - *geometry* - `TranscendentMetalRenderer` only rotates the matrix (0.3/0.5/0.2, 3.5 degrees per client tick), copied
    into `applySpin` (+ a slower second axis) but **disabled** (the `renderItem` call commented out on request).
  - *colour modulation* - `GaiaSpiritRenderer` (hue over 180 ticks) and `RainbowOverlayRenderer` (base colour x hue over
    90 ticks) only set `glColor`; both hues mix into the one icon draw, each on its own random period and phase.
  - *translucent extra passes* - `InfinityRenderer#renderHalo`/`renderPulse`, `CosmicNeutroniumRenderer#renderHalo` and
    `GlitchEffectRenderer#applyRedGlitchEffect`/`applyCyanGlitchEffect`, public statics in inventory space, drawn every
    frame on top: genuinely simultaneous.
  - *whole-icon replacements* - `UniversiumRenderer` (shader over the sprite), `CosmicNeutroniumRenderer` and
    `InfinityRenderer` draw the icon themselves, so two cannot stack; one plays per window over the base, additively (the
    "everything at once" burst) or normally.
  - *playback is random, not a rotation* - `rollWindow(tick)` re-rolls per window: layer (never the one just played),
    length (10..39 ticks), additive burst (35%), CosmicNeutronium halo (50%), where the glitch burst starts (60% chance,
    8 ticks, ghost offset re-rolled every 2 ticks). Hue cycles get a random period and phase per session
    (`gaiaPeriod`/`rainbowPeriod`/`gaiaPhase`/`rainbowPhase`): nothing repeats on a fixed clock.
  The opposite of `MTDynamicItemHelper` (one effect per damage value; stacking renderers not supported).
- Name: lang key `Material.chaosmatter` in both lang files, looked up by `IOreMaterial#getLocalizedName()`
  (`"Material." + name.toLowerCase()`); `mDefaultLocalName` only the fallback.

## Galacticraft hook: 高速上升自动开星系 GUI (`MTGalacticraftSpaceHandler`)
- A **player** crossing a rocket's atmosphere-leave altitude while climbing at **256 格/s 或更高** gets GC's celestial
  selection screen pinned to **tier 0** (Earth only), server side; the screen arrives over GC's
  `C_UPDATE_DIMENSION_LIST` packet.
- **Overworld only**: `player.dimension == ConfigManagerCore.idDimensionOverworld` (GC's field, not a hardcoded 0). On
  the Moon or in orbit nothing happens.
- GC's own site: `EntitySpaceshipBase#onUpdate` (`posY > IExitHeight#getYCoordinateToTeleport()`, or `1200` when the
  dimension does not implement `IExitHeight`) -> `onReachAtmosphere()` -> `EntityTieredRocket#onReachAtmosphere` ->
  `WorldUtil#toCelestialSelection(player, stats, getRocketTier(), MapMode.TRAVEL)`. Only `WorldProviderOrbit` implements
  `IExitHeight` in GC core, so the Overworld's altitude is the 1200 fallback - copied verbatim, so a pack's own provider
  cannot disagree with it.
- **256 格/s can never be a rocket**, hence the player: `EntityTier1Rocket` sets `motionY = -d * cos(...)` with
  `d = min(timeSinceLaunch / 150, 1)` = at most **1 格/tick = 20 格/s**. `y = 1200` at still >= 12.8 格/tick needs **50
  TNT** at the feet from sea level (~798 格/s off the pad, 267 格/s at the crossing); **49 falls short at 247.7 格/s**; 40
  is the smallest pile reaching 1200 at all (`tmp/tnt-launch/reach1200.py`).
- **A living-player feature**: `Explosion` applies damage and knockback together, so the first of the 50 TNT deals 46
  damage and kills; the corpse flies on, but non-`isEntityAlive()` players are skipped. Hence **creative**.
- Tier 0 = Earth only: `WorldUtil#getPossibleDimensionsForSpaceshipTier` always adds the Overworld and filters planets
  through `IGalacticraftWorldProvider#canSpaceshipTierPass` - the Moon already needs tier 1.
- Registered from `CommonProxy#preInit` **only when `Loader.isModLoaded("GalacticraftCore")`** (GC arrives only through
  Galaxy Space, so its classes must not be touched otherwise), on the **FML bus**: `TickEvent.PlayerTickEvent` is FML,
  unlike `MTProcessHandler`'s Forge-bus `WorldEvent`. Trigger is the upward crossing alone (`prevPosY <= exit < posY`,
  `motionY >= 256 / 20`), once per flight, no state. Both fake-crossing paths move `prevPosY` and `posY` *together*
  (`Entity#setPositionAndRotation`, `Entity.java:1259-1261`, is the path of a teleport and of the client's movement packet
  `NetHandlerPlayServer#processPlayer:394`), and that packet is handled outside the entity tick (`MinecraftServer#tick`:
  `worldserver.tick()` at 696 vs `networkTick()` at 730) while `PlayerTickEvent.END` fires inside `EntityPlayer#onUpdate` -
  either order leaves exactly one tick seeing the crossing. `player.motionY` is the server-side impulse the explosion
  applied to the `EntityPlayerMP`.
- Off switch `Config.general.GALACTICRAFT_FAST_ASCENT_OPENS_SPACE_GUI` (category `General`, default `true`).
- **Caveat for non-host players:** `NetHandlerPlayServer#processPlayer` (`build/rfg/minecraft-src`) rejects a reported
  move when `max(|dx|, |motionX|)^2 + max(|dy|, |motionY|)^2 + max(|dz|, |motionZ|)^2 > 100` **and** the player is not
  the single-player host, teleporting to `lastPos`. 12.8 格/tick clears it alone: the integrated-server host flies, a
  dedicated server / LAN guest may be corrected below 1200 (a source reading, not an in-game test). Raiseable - see
  "Vanilla 'moved too quickly' 上限".

## Vanilla "moved too quickly" 上限 (`MixinNetHandlerPlayServer_MovedTooQuickly`)
- **那行判定是 Forge 的构建期源码补丁，不是任何模组**：`forgepatches.zip` 的
  `net/minecraft/network/NetHandlerPlayServer.java.patch` 把 `Math.min` 换成 `Math.max`（注释
  `//BUGFIX: min -> max, grabs the highest distance`），所以 `processPlayer` 的平方距离是"客户端上报位移"与"实体自身
  motion"**逐轴取大者**（见 `build/rfg/minecraft-src/.../NetHandlerPlayServer.java:341-347`，阈值在同方法 347 行）。
  Forge 无开关，本地 528 个 GTNH 模组 jar 也没别的模组改这行。
- 阈值由本 mod 的 late mixin `MixinNetHandlerPlayServer_MovedTooQuickly` 抬高：`Config.general.MOVED_TOO_QUICKLY_THRESHOLD`
  （category `General`，**默认 `2000.0`**），**只升不降**（`configured > original` 才用配置值，设成 100 及以下等于
  关闭）。配置值在 `processPlayer` **运行时**读，不是收集时用 `setApplyIf` 判定，所以与 GTNHMixins 何时收集 late
  mixin 列表无关（本 mod 配置要到 `preInit` 才读）。
- **和 Hodgepodge 共存**：它的 `MixinNetHandlerPlayServer_DisableMovedTooQuickly` 也改同一常量
  （`@ModifyConstant(method = "processPlayer", constant = @Constant(doubleValue = 100.0D, ordinal = 0))`，只在
  `FixesConfig.movedTooQuicklyThreshold > 100.0` 时应用，配置在 `config/hodgepodge.cfg` 的 `[fixes]` 段键
  `D:movedTooQuicklyThreshold`）。同一常量上的两个 `@ModifyConstant` 是**串接**而非冲突（冲突的是
  `@Redirect`/`@Overwrite`，游戏起不来），故最终上限 = max(原版 100、Hodgepodge、本 mod)；本 mixin 用
  `priority = 1500`（Hodgepodge 继承默认 1000）保证后应用。
- 默认值锚点：50 个 TNT 脚下起爆瞬间 |motionY| = 50 x 0.7975 = 39.875 格/tick → 平方 1590.016，是整段爬升里检查看到
  的**最大值**（只出现在起飞那 tick，之后单调衰减，y=1200 时约 13.4 格/tick）。默认 `2000.0` = 44.72 格/tick，比
  1590 多约 26% 冗余（≈56 个 TNT）；`1.7976931348623157E308` 是彻底关掉。判定在**服务端**，生效的是服务端那份配置。

## `/messtech GoUp [秒数]` (`MTCommand` / `MTGoUpFlight`)
- `MTCommand`：根指令 `messtech`，唯一子命令 `GoUp`，参数秒数（默认 30），权限等级 2（OP），发送者必须是玩家（没有
  目标选择器）。注册在 `CommonProxy#serverStarting`（`FMLServerStartingEvent#registerServerCommand`），飞行处理器
  在 `preInit` 里 `MTGoUpFlight.init()`。
- 效果：以**固定速度 14.0 格/tick = 280 格/s** 抛向空中 N 秒（默认 30 s = 600 tick）。不是给一次冲量，而是**每 tick
  重设 `motionY` 并推进位置**，重力和阻力都改不了它。
- 为什么是 14.0：钩子的线是 256 格/s = 12.8 格/tick（`MTGalacticraftSpaceHandler`），14.0 超过去；被原版物理衰减一
  tick（`(14 - 0.08) * 0.98 = 13.64` 格/tick = 272.8 格/s）仍 > 12.8，所以两个 `PlayerTickEvent` 谁先谁后都不影响；
  平方 196 又远低于 `MOVED_TOO_QUICKLY_THRESHOLD` 的默认 2000。到 y=1200 约 82 tick（4.1 s），默认 30 s 约到 8400 格。
- **为什么必须 `setPositionAndUpdate` 而不能只设 `motionY`**：1.7.10 里玩家位置客户端权威
  （`NetHandlerPlayServer#processPlayer` 最后 `setPositionAndRotation(客户端上报位置)`），服务端单方面设 `motionY` 会被
  下一个 `C03PacketPlayer` 顶掉。`EntityPlayerMP#setPositionAndUpdate` → `setPlayerLocation`
  （`NetHandlerPlayServer.java:443-451`）会移动服务端实体、把 `hasMoved` 置 false（本次上报位置不被采用，浮空踢人
  检查也走不到）并回发 `S08PacketPlayerPosLook` 钉住客户端。
- S08 的 Y 特意写成 `y + 1.62`，抵消客户端 `posY → boundingBox.minY` 的 1.62 偏移，客户端下一包上报的 Y 就落在
  `lastPosY` 上（`processPlayer` 的 `hasMoved` 追赶判定要求 `Δy² < 0.01`），于是 `hasMoved` 每 tick 都能重新变
  true —— **移动包照常跑，钩子依赖的 `PlayerTickEvent` 照常触发**，这正是指令存在的目的。
- 处理器挂在 `TickEvent.ServerTickEvent` 的 END（世界与移动包之后，位置以它为准），跳过已死亡、世界为空或已登出的
  玩家，避免 map 里长期持有实体。
- 与配置耦合：平方 196 **高于原版的 100**，指令本身就依赖 `MOVED_TOO_QUICKLY_THRESHOLD` 被抬高（默认 2000 满足）；
  配置更低时额外发一条警告（`command.messtech.goup.threshold.low`），而不是让玩家莫名被拉回去。
- 副作用：30 s 飞完在约 8400 格，掉下来要很久，落地/掉出世界按原版规则处理。

## 在线模式会话缓存 (`/pfc`，从 ProfileCached 移植)
- 来源：独立模组 **ProfileCached**（`one.tranic.pfc`，Forge 1.20.1，GPL-3；本仓库同为 GPL-3）。它把 player name ->
  `hasJoinedServer` 的结果缓存起来：缓存命中的玩家**不再请求 Mojang 会话服务器**，所以会话服务器宕机时老玩家照样能进服，
  日常登录请求也大幅减少（可避免繁忙服务器 IP 被临时拒绝）。移植后只保留这套行为，原模组的 YggdrasilProxy 反射兼容层
  （`one.tranic.t.proxy`）不适用，未移植；原模组"仅在线模式 + 专用服务器"的适用范围照搬。
- 文件：`common/auth/MTSessionService`（`YggdrasilMinecraftSessionService` 子类，重写 `hasJoinedServer`）、
  `MTProfileCache`（Guava `Cache<String, MTCachedProfile>`，按配置的超时 `expireAfterWrite`）、`MTCachedProfile`
  （profile + lastLoginIp）、`MTLoginAddresses`（登录 IP 的短期记录）与 `common/command/MTProfileCachedCommand`。
  原模组用 Caffeine，1.7.10 的 Guava 就够，没加依赖。
- 注入方式：**早期 mixin** `MixinMinecraftServer_ProfileCached` 把 `MinecraftServer` 构造器里的
  `field_152364_T.createMinecraftSessionService()`（反编译/字节码可确认就是这个调用，`@Redirect` 的 target 逐字对应）
  redirect 成 `new MTSessionService(...)`，`NetHandlerLoginServer` 于是走缓存服务；`@Mixin` 在
  `mixins.MessTech.json` 的 **`"server"` 列表**里，客户端（含单人/LAN 的集成服务器）保持原版服务不变。
- **为什么必须是早期 mixin**：专用服务器在 FML 加载模组**之前**就 `new DedicatedServer` → `MinecraftServer.<init>`
  （会话服务在这里创建），晚期 mixin 注册时该类已经加载完。也正因为如此，`MinecraftServer` 构造时配置还没被 GTNHLib 读，
  `MTSessionService`/`MTProfileCache` 只在**第一次登录**时才读 `Config.profilecached` 并懒建缓存（超时值变化会重建）。
- 缓存语义（与 `PFCSessionService` 对齐）：`ENABLED=false` → 直接走真实会话服务器且不写缓存；缓存命中且
  （`VERIFY_LAST_IP=false` 或没有可比对的地址）→ 直接返回缓存的 profile（UUID + 材质属性，1.7.10 的皮肤/披风属性也
  在里面）；`VERIFY_LAST_IP=true` 且地址与缓存记录不同 → 丢条目、交回 Mojang 验证后重新缓存；未命中 → 真实验证，
  `null` 不缓存，`AuthenticationUnavailableException` 照旧向上抛（缓存命中在前，所以宕机时老玩家能过）。
- **IP 校验的 1.7.10 差异**：1.20.1 的 `hasJoinedServer(GameProfile, String, InetAddress)` 带地址，1.7.10 authlib
  1.5.21 只有 `hasJoinedServer(GameProfile, String)`，而验证跑在 `User Authenticator #n` 线程里看不到登录处理器。
  因此 `MixinNetHandlerLoginServer_ProfileCached` 在 `NetHandlerLoginServer#processEncryptionResponse` 的 HEAD（起线程
  之前，profile 已从 Login Start 包读进 `field_147337_i`）把 `field_147333_a.getSocketAddress()` 记进
  `MTLoginAddresses`（Guava 5 分钟过期，给流离的尝试兜底），`MTSessionService` 再做比对。`VERIFY_LAST_IP` 默认关
  （原模组默认也关），关时缓存不绑定地址。
- 配置：`Config.profilecached`（`ENABLED` / `DEBUG` / `RESULT_TIMEOUT` 分钟，≥10、默认 1440 / `VERIFY_LAST_IP`），
  四个字段都带 `@Config.Reloadable("pfc")`，`/pfc reload` 用
  `ConfigurationManager.reloadConfig(Config.class, MTProfileCache.RELOAD_ID)` 重读 `config/MessTech.cfg` 再清空缓存
  （与原模组"reload 后缓存全空"一致）。`/pfc clean <name>` 按**名字**清条目（离线玩家也能清），`cleanall` 清全部，
  `size` 打印 `cache.size()`；全部权限等级 3，命令只在专用服务器注册（`CommonProxy#serverStarting` 里判
  `FMLCommonHandler#getSide`）。
- 安全性是**原模组自带的取舍**：条目有效期（默认 24 h）内服务端不再向 Mojang 复核，改名易主的旧条目在这段时间里仍被
  信任；`VERIFY_LAST_IP` 把信任范围收窄到上次登录 IP。文档/注释里都按这个口径写，不要写成"更安全"。
- 语言键：`command.pfc.*` 与 `messtech.config.profilecached*` 进中英两份 lang。`/pfc` 的输出全部是
  `ChatComponentTranslation`，跟随发送者语言。
- 验证记录：`./gradlew compileJava` 通过，Mixin AP 的 refmap 把登录 mixin 映射到
  `NetHandlerLoginServer.func_147315_a`（生产名）；`./gradlew runServer -PrunServerWorkingDirectory=run/probe-server`
  起专用服务器通过，`-Dmixin.debug.verbose=true` 日志里有
  `Mixing MixinMinecraftServer_ProfileCached from mixins.MessTech.json into net.minecraft.server.MinecraftServer`，
  `Preparing mixins.MessTech.json (8)`（1 通用 + 5 客户端 + 2 服务端）。登录 mixin 只在首次有人登录时才随
  `NetHandlerLoginServer` 加载，端到端缓存命中需要真实 online-mode 客户端，当前只做到 mixin/refmap/编译期校验；
  `/pfc` 本身随服务器启动注册（`FMLServerStartingEvent`）。

## 指令别名（`/addAlias` / `/addAliasClient`，从 CommandAlias 移植）
- 来源：独立模组 **CommandAlias 4.0**（`com.darkere.commandalias`，NeoForge 1.21，MIT）。保留原模组的两个顶层入口：
  `/addAlias "<别名>" -> "<命令>"`（权限等级 4）和 `config/commandaliases.txt`（每行 `别名 | 命令`）。别名根不挂在
  `/messtech` 下，和原模组一样直接使用 `/别名 ...`。
- 文件：`common/command/alias/MTCommandAliasRegistry`（读取/写回、别名前缀匹配、`%名称%` 参数替换与动态注册）、
  `MTCommandAddAlias`、`MTCommandAliasRoot`；在 `CommonProxy#serverStarted` 调用
  `MTCommandAliasRegistry.registerCommands(MinecraftServer.getServer())`，此时所有模组的普通服务器指令都已注册，
  可以完整检查根名冲突。
- 1.7.10 没有 Brigadier 命令树，因此按别名首词共享一个 `MTCommandAliasRoot`；调用时在已注册别名里取最长的完整前缀，
  余下参数先按出现顺序替换命令模板里的 `%...%` 对，再原样追加。例：`warp | tp %player%` 执行 `/warp Steve 0 64 0`
  -> `tp Steve 0 64 0`。命令模板交给原版命令管理器执行，所以目标指令自己的权限检查照常生效；别名根本身和原模组
  一样不额外要求权限。
- 服务端按完整别名跟踪本次展开链。重复进入同一个别名或超过 16 层时停止，指令结束或抛出异常后清除记录。
- `/addAlias` 会立即把新别名写入文件并动态注册新的首词命令根，不需要重启；别名根与其他模组/原版命令重名时拒绝添加，
  启动时读到重名项则跳过并记录警告。手工编辑配置文件仍需服务器重启后生效（原模组提示的 `/reload` 在 1.7.10
  没有对应的通用命令重注册机制）。
- **客户端本地映射 `/addAliasClient`**（`client/command/alias/*`）：只修改当前客户端的
  `config/commandaliases-client.txt`，格式同样是每行 `别名 | 命令`，并在 `ClientProxy#preInit` 注册。例：
  `/addAliasClient "1" -> "home 1"` 后输入 `/1`，客户端先展开成 `/home 1`，再交回正常客户端命令分发；客户端没有
  同名本地命令时，服务端只会收到 `/home 1`，完全看不到 `/1`、`/addAliasClient` 或本地文件。
- 客户端映射支持与服务器版相同的多词别名、最长前缀和 `%...%` 参数替换；本地目标也可以是另一个客户端命令，因此
  可以链式解析，并用 16 层展开上限拦截循环。别名根若与已有客户端命令（包括 `addAliasClient`）重名，添加或加载时
  会拒绝/跳过。`/addAliasClient` 添加后立即生效，手工改文件需要重启客户端。
- 语言键：`command.addalias.*`、`command.alias.usage`、`command.addaliasclient.*`、`command.clientalias.usage`
  同时进中英两份 lang；别名本身与命令模板保持用户输入，不翻译。

## 滋养与饱腹代偿联用

满血时联用这两个效果可以无消耗抵伤，这是保留的彩蛋。`MTSustenanceEffects.compensateDamage`
按当前饥饿度和已有零头计算抵伤，`MixinAppleCoreMutator_Nourishment` 阻止满血时扣减饥饿度。
单次超出可抵扣量的伤害照常结算。

## 混沌终焉·虚无贯星弓 (`MTItemVoidstarBow` / `MTEntityVoidstarArrow`)
- `item.messtech.voidstarBow.name` = `混沌终焉·虚无贯星弓` / `Chaos Finale: Voidstar Piercer`; registry `VoidstarBow`,
  unlocalized `messtech.voidstarBow`, tab `tabCombat`, max stack 1, durability 1,024 (`MTItemVoidstarBow.MAX_DAMAGE`).
- Plain `ItemBow` except **draw length**, **sub-modes** and **no ammunition**: `f < 0.1` no-fire floor, Power / Punch /
  Flame and the enchantment table are vanilla's; projectile, charge effect, icons, glint, draw length and sub-modes are
  this mod's. The bow fletches its own arrow, so firing needs no arrow item: `onItemRightClick` starts the draw itself
  instead of letting vanilla's `ItemBow` gate it on `Items.arrow`, and `onPlayerStoppedUsing` neither checks for nor
  consumes one (the Infinity enchantment therefore has nothing to save).
- **Sub-modes (`MTItemVoidstarBow.MODE_PIERCE` / `MODE_DE`) via sneak + right click.** Mode in the stack's NBT
  (`MTVoidstarMode`): per-bow, survives a relog, missing or out of range = `MODE_PIERCE`. `onItemRightClick` **must not
  call `super`**: vanilla's `ItemBow` starts the draw there (gated on an arrow), and on the sneak path that would fire on
  shift release. The override starts the draw itself after posting `ArrowNockEvent`, returns early on both sides for the
  switch, and only the server writes the mode. `ChatComponentTranslation` message (not a translated string) so each player reads
  their own language: `messtech.voidstarBow.mode.pierce` / `.mode.de`, tooltip `messtech.voidstarBow.tooltip.mode` +
  `.modeName.*`. A block GUI takes the click first (`ItemInWorldManager#activateBlockOrUseItem` ->
  `onBlockActivated`): switch while aiming at air.
- **DE mode's one explosion**: first block contact calls `MTExplosionDE` (DE's reactor explosion port) on that block with
  `Config.voidstarbow.VOIDSTAR_BOW_DE_POWER` - default **20**, DE's full reactor, {@code 2 + fuelFraction * 18} (2 empty, 20 full),
  a 200 block radius - then removes the arrow. No tunnel: nothing blasted, nothing drilled, the whole difference to pierce
  mode. A shot hitting nothing still detonates when its flight ticks run out (never vanishes after 600 blocks); an entity
  hit ignores the mode and still goes through `MTBowKill`.
- **Draw = `Config.voidstarbow.VOIDSTAR_BOW_DRAW_TICKS` ticks, 80 by default (four seconds)** against vanilla's one.
  `onPlayerStoppedUsing` keeps vanilla's curve (`f = (f*f + 2f)/3`, the `f < 0.1` floor, cap 1) and only divides by the
  configured length instead of `20.0F`, so arrow speed (`1.2 + 1.8 * draw`), the `isCritical` mark and the circle's unfold
  stretch with it; the firing minimum stays the same fifth (~0.7 s). Four seconds is what the charge effect was designed
  around (the Yes Steve Model pack unfolds over four seconds). **One pose does not follow**: vanilla's first-person bow
  pose ramps over twenty ticks in `ItemRenderer` line 466 (`f11 = f10 / 20.0F`), a hardcoded client constant only a coremod
  could change, so the arm stops after 1 s while the charge goes on - the config file and the class comment both say so.
- **Icons** (`assets/messtech/textures/items/bow/`): `voidstarBow_standby` + `_pulling_0/1/2`, each a **16 x 256** PNG =
  16 frames of 16x16, `.mcmeta` `{"animation": {"frametime": 2}}` (32 ticks per loop) - animated item-atlas icons work in
  1.7.10, like the piggy strips (see "A Piggy + MTDynamicItemHelper"). Frame alpha of all four is bit-identical to vanilla's
  `bow_standby`/`bow_pulling_N.png` (64/64 frames): vanilla's size, colours only.
  - Art: vanilla bow in a void-metal ramp (`#2a1140` to `#a462e8`, vanilla's shading), cyan-to-white energy string,
    white-lilac shimmer along the arc once per loop, void-glow pulse of two cycles per loop (no 15 -> 0 jump). Generator
    `tmp/chaosbow/gen_voidstar_textures.py` (deterministic, reads the 1.7.10 client jar); sheet
    `tmp/chaosbow/preview_voidstar.png`.
  - **The pull frames can only come from the Forge hook**: `EntityPlayer#getItemIcon` (line 2051 in
    `build/rfg/minecraft-src`) picks the draw frame only for `itemStackIn.getItem() == Items.bow`, an identity check a
    subclass never passes, else
    `itemStackIn.getItem().getIcon(itemStackIn, pass, this, itemInUse, itemInUseCount)` (line 2070) - Forge's player
    sensitive `Item#getIcon(ItemStack, int, EntityPlayer, ItemStack, int)`, which `MTItemVoidstarBow` overrides with
    vanilla's cut-offs (>= 18 ticks `_pulling_2`, > 13 `_pulling_1`, > 0 `_pulling_0`) kept as *fractions* (90%, 65%) of
    `Config.voidstarbow.VOIDSTAR_BOW_DRAW_TICKS`. It is handed the *player's* `itemInUse`, so others see the pull too:
    `EntityOtherPlayerMP#onUpdate` (lines 86-96) rebuilds it from the "eating" flag `EntityPlayer#setItemInUse` sets server
    side (`EntityPlayer.java:2183`).
- **The glint**: `Item#hasEffect(ItemStack)` returns `true`, so the purple enchantment glint is drawn wherever the bow
  renders (`ItemRenderer.java:132` in hand, `RenderItem.java:561` in the inventory), enchanted or not.
- **The magic circle** (`MTMagicCircleRenderer`, client only, on `MinecraftForge.EVENT_BUS` from `ClientProxy#preInit`):
  seven independent sprites in `textures/misc/voidstarCircle.png` (1024×1024). The `.png.mcmeta` enables linear
  filtering and clamping. `Sprite` measures UVs from the top left of the PNG and samples within the first and last
  texel centres of each sprite to avoid bleeding across tile boundaries.
  - The twelve-petal inner ring, six-pointed star, rune ring and six crescent seals unfold with the configured draw
    duration. Pierce uses cyan/violet and DE uses orange/gold. The plane follows the player's interpolated yaw and
    pitch with an open centre. The inscriptions use alpha blending. Motes, flares and the wave use additive blending.
  - `PlayerUseItemEvent.Stop` provides the remaining use ticks before the client clears the stack. Each release
    freezes the pose and charge fraction. The markings fade in place over 0.25 seconds. A full draw emits one
    0.65-second wave measured from reaching full charge, so releasing early never starts it and releasing late
    never restarts it. A new draw can overlap the previous fade.
  - Only the local player gets a circle because the renderer checks `Minecraft.thePlayer`. Other clients reconstruct
    the basic use pose in `EntityOtherPlayerMP#onUpdate` from the synced eating flag.
- **The arrow** (`MTEntityVoidstarArrow`, entity id 1, registered in `CommonProxy#preInit`, rendered with vanilla's
  `RenderArrow` from `ClientProxy#preInit`):
  - **Straight flight**: `getLook(1.0F)` direction, zero spread (no `setThrowableHeading` jitter of up to 0.0075 per axis),
    speed `1.2 + 1.8 * draw` blocks per tick, written into the motion at the start *and* end of every tick so vanilla's
    `motion *= 0.99` and `motionY -= 0.05` (`EntityArrow.java` lines 454-457) never apply - a full draw is exactly 3.0
    blocks per tick, no drop. Writing after the move keeps the motion constant for `EntityTrackerEntry`.
  - **It drills on**: contact is vanilla's (ray trace stops the arrow on a block, entity scan kills it on a mob, so a mob in
    front of a block is hit first); a block contact tick is the one that advanced less than the arrow's speed
    (`advance < speed * 0.995` - vanilla backs off 0.05 blocks, 4.2% of `MIN_SPEED` and 1.7% of `MAX_SPEED`, while an open
    tick advances exactly the speed because `applyAim` overwrote the motion). Then `onBlockContact` blasts the piece between
    the last blast and the face ahead (`World#func_147447_a` from where the arrow sits along its aim) and **does not remove
    the arrow**: the block it was stuck in is gone, so vanilla's in-ground branch finds another block next tick, clears the
    flag and releases it. One shot into a mountain carves a corridor until `MAX_FLIGHT_TICKS` (200 ticks = 600 blocks at
    full draw).
    - Pieces back to back: `blastX/Y/Z` starts at the muzzle and moves to the face of every contact, so no block is scanned
      twice.
    - `stuckTicks` counts ticks held by blocks; above `MAX_STUCK_TICKS` (6) the flight ends with the bang (`finish`). Two of
      those ticks belong to a contact that *did* go through, so the limit is for bedrock, a protection plugin or an
      explosion resistant block.
    - A tick where vanilla *bounced* the arrow (an entity refusing the damage, e.g. a creative player: the motion ends up
      backwards) is an entity hit, handled by the bow's kill.
  - **The client does not know the aim: it takes the spawn velocity.** FML's `IThrowableEntity` is why:
    `FMLMessage.EntitySpawnMessage#toBytes` writes velocity only for one (the `instanceof` branch next to the data watcher
    stream) and `EntitySpawnHandler#spawnEntity` calls `setVelocity`; vanilla's `EntityArrow` is not one. **Without it a real
    bug in game**: zero motion on the fresh client copy, `applyAim` wrote the *default* `(0, 0, 1)` (due south, level), so
    the arrow flew sideways at three blocks per tick until position updates dragged it back - "the arrow flies flat and to
    my right, then corrects". `adoptSyncedAim` now takes `aim`/`speed` from the client's motion each tick, and
    `MIN_AIM_LENGTH` (at most the first tick) holds the spawn packet's orientation instead of recomputing from zero motion
    (`atan2(0, 0)` is 0: yaw 0, pitch 0).
  - **Entity hits use the bow's true kill**: vanilla's hit (damage, knockback, sound) happens inside `super.onUpdate` and the
    arrow is then dead, which is how an entity hit is recognised at all (a block contact never kills the arrow now).
    `findHitEntity` repeats vanilla's scan on the same step: box around the step, every box expanded by `0.3` blocks,
    `AxisAlignedBB#calculateIntercept`, closest intercept, shooter excluded. The kill is
    `MTBowKill.INSTANCE.kill(victim, shooter, this)`, the same `MTKillBase` branch the tunnel uses, so the two kill paths
    cannot drift apart. A bounce counts too.
  - Never pickable (`canBePickedUp = 0`). Aim, speed, muzzle, last blast point and stuck counter go to NBT: an arrow saved
    mid-air by a chunk unload resumes on the same line without re-blasting its tunnel.
- **The tunnel** (`MTExplosionTunnel#blast`, server side; the client learns of it from block change packets and deaths):
  blocks whose centre is within `Config.voidstarbow.VOIDSTAR_BOW_TUNNEL_RADIUS` (default **6.0** = thirteen by thirteen; 0.5 = the
  line's single column, 1.5 = three by three, 2.5 = five by five) of a blast piece are destroyed, and every living thing
  within that radius dies by `MTBowKill`.
  - One block steps, each opening only a `ceil(radius)` cube around the point reached - not the segment's bounding box,
    which for a 128 block flight at 45 degrees would be 90 x 90 x 90 (729,000 blocks) scanned to destroy a few hundred. Half
    a block of slack per step is what makes `ceil(radius)` enough.
  - Survives: air, fluids (vanilla explosions do not destroy them either), `getBlockHardness < 0` (bedrock, the portal, GT's
    unbreakable blocks), `getExplosionResistance > 100` (obsidian 600, stone 30, GT machine casings 10-20: "everything a
    player can mine, nothing meant to be blast proof"). **Nothing is dropped** - the tooltip says so.
  - **Living things die by `MTBowKill`, the bow's branch of `MTKillBase`**, shared by both kill paths - a direct hit
    (`onEntityHit`) and this sweep. Ladder (see the piggy's section): `Float.MAX_VALUE` with the `"infinity"` type (walks
    past armour sets that cancel every other type), armour piercing + creative mode, the fire hit for fire-only death gates,
    then zero health + `onDeath` by hand (no damage cap or invulnerability flag intercepts). A survivor is handed back
    (`restore`) and the thrower told with `messtech.voidstarBow.kill.failed`.
    - **v1 used the overheal exploit instead**: `heal(1 << 31)` (the old tooltip amount) plus hand written `setHealth` and
      `onDeath`, because `EntityLivingBase#heal` (lines 795-805) starts with
      `amount = ForgeEventFactory.onLivingHeal(this, amount); if (amount <= 0) return;` (a wrapped heal does nothing) and
      1.7.10 runs `onDeath` only from `attackEntityFrom` (`EntityLivingBase.java:931-941`). `MTOverheal` is gone; the ladder
      reaches everything it did and more.
    - The branch's `accepts` refuses the shooter (the tunnel starts at the muzzle, inside the archer); the tunnel pass also
      skips `victim == source` and `findHitEntity` excludes the shooter - three times over, but only the branch's copy is
      load-bearing.
    - The branch exists for its two messages, `death.attack.messtech.voidstar` (`%1$s` is the victim, the archer
      deliberately not named) and `messtech.voidstarBow.kill.failed`: `MTBowKill` hands them to the base constructor, so a
      bow kill is not announced with the piggy's line.
    - Size counts as well as position: reach = `radius + max(width, height) / 2`, so half a horse or boss inside is caught.
    - Already dead or dying (`isDead` or health <= 0) is skipped - an entity at zero health whose death path never ran
      cannot be killed by a second call either.
  - **Letting go heals the archer to full** (`Config.voidstarbow.VOIDSTAR_BOW_HEALS_SHOOTER`, default **true**,
    `MTItemVoidstarBow#onPlayerStoppedUsing`): `player.heal(max - current)`, a real heal of the difference, so the heal path
    runs (Forge heal event included) and the archer cannot pass their maximum. In the same `!world.isRemote` branch that
    spawns the arrow, so a failed shot (draw too weak) heals nothing.
  - A player's shot posts `BlockEvent.BreakEvent` per block and leaves it standing if a protection mod cancels it; the
    vanilla "block destroyed" effect (`World#playAuxSFX` id 2001, what `Explosion` sends per block) goes out only within 12
    blocks of the impact - one packet per block over a long tunnel is what makes big explosions lag.
  - A piece longer than `Config.voidstarbow.VOIDSTAR_BOW_TUNNEL_LENGTH` (default **128** blocks) keeps its far end, drops the near one:
    the wall the arrow is pressed against is what the player looks at. Per piece, so only a first-block shot that far is
    affected.
  - `Config.voidstarbow.VOIDSTAR_BOW_BREAKS_BLOCKS` (default **true**, category `VoidstarBow`) turns block destruction off - the arrow
    still flies straight and trails, it just stops at the wall. Per pass: `Config.voidstarbow.VOIDSTAR_BOW_ANNIHILATES_LIVING` (default
    **true**) turns the true kill off, so a server can have the tunnel without the living, or the kills without the damage.
- **Particles** (`MTEntityFXVoidstar`, `MTVoidstarFx`): three sparks along the step just taken (at 3 blocks per tick one per
  position would be a dotted line), a small burst at the face of every drilled block, the big one at the end - flash at the
  wall, sparks through the whole tunnel (muzzle position in data watcher ids 20/21/22, so every client can draw the burst
  although only the server destroys blocks) and vanilla `largeexplode`/`smoke`.
  - `messtech:particle/voidstarSpark`, registered **into the item atlas** by the bow's own `registerIcons`; particles use
    `getFXLayer() == 2`, the one atlas `EffectRenderer#renderParticles` binds for a custom icon (layer 0 is the vanilla
    particle sheet, `EntityFX#setParticleIcon` throws for it). Layer 2 -> `TextureMap.locationItemsTexture`
    (`EffectRenderer.java` lines 127-144).
  - Full bright (`getBrightnessForRender` -> `0xF000F0`, what vanilla's spell particles return) so the trail glows in an
    unlit cave; `noClip` on, sparks hang in the tunnel being dug.
  - Cheap on purpose (7 sparks): a shot into a mountain triggers it every few ticks.
- **The name wears the `magnetar` text effect** (`docs/text-fx/`): the lang entry itself carries the inline marker -
  `item.messtech.voidstarBow.name=§[mg]混沌终焉·虚无贯星弓§r` (`mg` is the short name, `§r` closes it), in both
  `zh_CN.lang` and `en_US.lang`. Effect text is ordinary text, so no Java hook and no `AnimatedTooltipHandler` is
  involved: whatever draws the name with the font - the tooltip's first line (`ItemStack#getTooltip` takes
  `getDisplayName()`), the inventory label, a chat item link - gets the field-line shader.
  - Markers are inline declarations (`§[name...]`) or the scoped form built from U+2064. Both alphabets are
    deliberately disjoint from the other marker-based text renderer in the pack (it uses U+2063 and the brace form),
    so the two systems claim only their own strings and can be installed together.
  - `EnumChatFormatting#getTextWithoutFormattingCodes` (patched by `MixinEnumChatFormatting_TextEffect`) strips them
    wherever vanilla wants unformatted text: search, command parsing, NEI lookups. A renamed stack shows the NBT custom
    name instead; put the same marker in the custom name to keep the effect.
  - If the effect stops showing up: check `Config.general.TEXT_EFFECTS`, and that
    `assets/messtech/shaders/text/magnetar.frag.glsl` is packed; the renderer falls back to plain text (first palette
    colour) when the shader or the mask cannot be used.
  - The old `STARFIELD` name animation is no longer registered on the bow. `MTStarfieldText` / `MTStarfieldTextRenderer`
    and `MTAnimatedTooltipHandler#addItemNameAnimation` remain as the tooltip-animation API: `init()` still registers
    their renderers, and the registration shape below is what any future name animation would use.
- **`MTAnimatedTooltipHandler#addItemNameAnimation` is the registration shape a name animation needs.** The first tooltip line is the
  display name, drawn by vanilla before any handler sees the tooltip, so it cannot be animated by adding a line. The handler
  recognises a renderer's line by its **visible text** (`rendererFor`), so an entry answering with the item's name
  suffices - it must not be appended, which is what the new `Entry#drawn` flag is for (`addItemTooltip`/`addAnimatedText`
  entries are drawn, name entries are not). The bow used to register `MTStarfieldText.INSTANCE` with the lang key as
  supplier this way; if a name animation comes back, the same supplier shape lets a resource pack rename follow.
  - **A registration like that has to use `OreDictionary.WILDCARD_VALUE` as the stack's damage - a real bug.** The first version
    registered `new ItemStack(MTItems.voidstarBow)`, damage 0; a damageable stack's damage *is* its durability damage,
    `ItemStackMap.actualDamage` is `stack.getItemDamage()` and the handler's map is keyed by it, so the effect worked on a
    fresh bow and stopped once fired - what "the rainbow effect does not show up" looked like. With `WILDCARD_VALUE` on the
    NBT-insensitive map (`ItemStackMap(boolean NBTSensitive)` with `false`, the constructor the handler uses)
    `DetailMap#getKeyType` answers `WildcardAll` (`isWildcard(damage)` and then `!NBTSensitive` -> `withWildcardTag`),
    landing the entry in the map's single `wildcard` field, and `DetailMap#get` returns that field **before** damage or NBT:
    every damage, every enchantment and a renamed bow covered - the same wildcard `MTItemPiggy`'s registration uses.
  - Tooltip plumbing underneath: NEI does post gtnhlib's `RenderTooltipEvent`
    (`codechicken/nei/util/RenderTooltipEventHelper`, from `GuiContainerManager` line 633) and honours `alternativeRenderer`
    (line 648), and the marker NEI appends to the first line (`GuiDraw.TOOLTIP_LINESPACE = "\u00a7h"`) is a section code, so
    `MTTextAnimation.visibleText` strips it and the name still matches.

## 彩虹小扳手 (Rainbow Wrench) - GT5U tool / wrench registration

A GT5U tool item with an animated rainbow icon and three pinned numbers (耐久 `Integer.MAX_VALUE`、等级 325、挖掘速度
999). It is the reference for how this repo registers a **tool** rather than a machine/item:

- **Item**: `com.MessTech.common.items.MTRainbowWrench extends gregtech.api.items.MetaGeneratedTool` (`gt.metatool.messtech`,
  tool ID 100). One item hosts all tool IDs, like GT's `MetaGeneratedTool01`; `addTool(ID, name, tooltip, IToolStats,
  ToolDictNames.craftingToolWrench)` creates the entry, `GregTechAPI.registerWrench(stack)` puts it on
  `GregTechAPI.sWrenchList` (machine right-click wrenching, tool-box slot, pipe overlay, maintenance hatch).
  `MetaGeneratedTool` is created once from `MTItems` (`rainbowWrench`, static field, i.e. our preInit) and the item is
  registered by `GTGenericItem`'s constructor - not by `MTItems.registerItems()`.
- **Rendering comes for free**: GT's client init registers `MetaGeneratedToolRenderer` for every
  `MetaGeneratedTool.sInstances` entry (`gregtech/common/GTClient.java`), so no `IItemRenderer` is needed. The icon is
  `IToolStats#getIcon` -> `Textures.ItemIcons.custom("messtech", "tools/rainbowWrench")`, and `getRGBa` returns white so
  the art is untinted.
- **Icon asset**: `assets/messtech/textures/items/tools/rainbowWrench.png` is a vertical strip of 7 frames of 16x16 with
  a `.mcmeta` (`frametime: 2` = 100 ms/frame, the source GIF's delay; 7 frames = one turn/hue cycle). The frames were
  split from `tmp/wrench.gif` by `tmp/gen_wrench_complete.ps1`; the finished PNG is a placeholder **with the GIF's grey
  backdrop still opaque** - the art itself is expected to be re-cut with an alpha channel later (same command regenerates
  the strip from full-resolution frames in `tmp/wrench_icon_complete/`).
- **Stats**: `com.MessTech.common.items.tools.ToolRainbowWrench extends gregtech.common.tools.ToolWrench` inherits the
  whole wrench behaviour (dismantle machines, rotate blocks/pipes, AE2/IC2 wrenchables, 3 modes) and only overrides:
  `getBaseQuality() = 325`, `getSpeedMultiplier() = 999`, `getIcon`/`getRGBa`. GT computes the tooltip values as
  `harvest level = getBaseQuality() + material.mToolQuality` and `mining speed = getSpeedMultiplier() *
  material.mToolSpeed`, so the material must contribute **0** and **1.0**.
- **Material**: `com.MessTech.common.material.MTRainbow` - a `MaterialBuilder` material registered in an
  `IMaterialHandler` from the `@Mod` constructor (same timing as Chaos Matter), with `setTool(Integer.MAX_VALUE, 0,
  1.0F)` and **no** `add*Items()` calls, so no ingots/dusts are generated. It exists only as the stack's NBT
  `PrimaryMaterial` (tooltip's material name, "彩虹 lvl 325"). Its `mMetaItemSubID` stays -1 (nothing is generated).
- **Durability `Integer.MAX_VALUE`**: GT derives `GT.ToolStats.MaxDamage` as `100 * material durability * multiplier`, so
  only the stack NBT can hold the exact number. `MTRainbowWrench#prepareStack` writes the primary/secondary material,
  `MaxDamage = Integer.MAX_VALUE`, `Damage = 0` and `Mode = 0` when missing (idempotent, no writes afterwards).
- **Why `isItemStackUsable` is overridden**: `MetaGeneratedTool#getSubItems` is final and always feeds the creative tab
  (NEI follows) the bare stack plus a **Neutronium**-material copy - neither carries the Rainbow material. That method is
  the hook that sees both (it is called by `getSubItems`, by `getToolWithStats`, and by `getToolStats` before every
  tooltip/render), and GT already uses it for NBT fix-up (enchantments), so `prepareStack` runs there. Result: both
  creative entries, NEI's copies and every stack later held read the intended stats.
- **Obtaining**: one GT recipe, in the Fluid Solidifier pool (`GTRecipes.loadRecipes`): the single-use wrench's cast
  `ggfab:gt.ggfab.d1:31` (铸件（一次性扳手）, ggfab's `GGItemList.SingleUseWrenchMold`) is the reusable shape input -
  `get(0L)`, a non-consumed input exactly like GT's own molds - plus 1,000,000 L of molten Infinity
  (`Materials.Infinity.getMolten`), UHV, 325 s, output `MTRainbowWrench#createStack()` (the NBT-pinned stack, not a
  bare `new ItemStack`). There is no crafting-table recipe. Note that a single-block Fluid Solidifier tank tops out at
  256,000 L (`MTEBasicMachineWithRecipe` -> `getCapacityForTier`), so the 1,000,000 L recipe is only usable in the
  multiblocks that read the same pool, e.g. Mass Solidifier 大规模固化器 and Fluid Shaper 流体塑形机 - the latter's
  solidifier input hatch even lists this mold among its accepted molds (`MTEHatchSolidifier.solidifierMolds`).
- **Text**: lang keys are GT's meta-tool shape `gt.metatool.messtech.100.name` / `.tooltip` (see `zh_CN.lang`:
  `彩虹小扳手`, `按住左键以拆卸机器`) plus `Material.rainbowwrench` (the material's internal name is `RainbowWrench`,
  namespaced so it cannot collide with another addon's material); the tooltip's 耐久/等级/伤害/挖掘速度 lines are GT's
  own (`gt.item.desc.*`), nothing custom is added.
- **Verification**: `gradlew compileJava` (and `spotlessApply`), no runtime-only hooks. Gotchas that cost the most time
  are in `docs/GT5U-NOTES.md` §13 ("Registering an addon GT tool/wrench").

## `/kill` 实体选择器（从 1.20.1 移植：`MTCommandKill` / `MTEntitySelector` / `MTEntitySelectorParser` / `MixinCommandHandler`）
- 指令名不变，还是 `/kill`；权限等级改成 **2**（跟 1.20.1 `KillCommand` 一致；1.7.10 命令方块允许执行 ≤2 级，
  所以命令方块照旧能用，普通玩家不能）。无参数 = 杀自己；有参数 = 1.20.1 `EntityArgument.entities()` 的实体选择器。
- **注册方式**：`MixinCommandHandler`（early mixin）在 `CommandHandler#registerCommand` 的 HEAD 用
  `@ModifyVariable` 把 `ServerCommandManager` 构造时传入的 `new CommandKill()` 换成 `new MTCommandKill()`。
  这样 commandMap / commandSet 里只有我们的对象：`/help` 不会出现两条 kill，用法、权限、tab 补全都来自
  `MTCommandKill`。开关 `Config.commands.OVERRIDE_KILL`（默认 `true`）在**执行时**读（不在注册时读，所以不受
  类加载顺序影响）；关闭时 `MTCommandKill` 精确复刻原版行为（0 级、只杀自己、忽略参数、原版 usage/提示）。
- **解析**：`MTEntitySelectorParser` 逐项照 1.20.1 `EntitySelectorParser` + `EntitySelectorOptions` —— 每种
  选择器的默认值、`!` 取反、选项的适用性（canUse）规则、错误 key 都保留。`MTEntitySelector` 照 `EntitySelector`
  做“收集 → 排序（nearest/furthest/random）→ 截断到 limit”。
  - 类型：`@p`（最近玩家，limit 1）、`@a`（全部玩家）、`@r`（随机玩家，limit 1）、`@s`（执行者自己；1.7.10
    里只有玩家能当命令实体）、`@e`（全部已加载实体，附带 `isEntityAlive` 过滤），以及普通玩家名 / 玩家 UUID。
  - 选项：`name`、`distance`、`level`、`x/y/z`、`dx/dy/dz`、`x_rotation/y_rotation`、`limit`、
    `sort`、`gamemode`、`team`、`type`、`nbt`、`scores`。`tag` / `advancements` / `predicate` /
    `type=#标签` 在 1.7.10 没有对应物，**显式报错** `argument.entity.options.unsupported`，不会静默放过。
    `type` 的写法两种都认：1.7.10 注册名（`Zombie`）和 1.20.1 风格（`zombie` / `pig_zombie`），比较时忽略大小写
    和下划线；`player` 单独处理（等同于只选玩家）。
  - 1.7.10 旧写法也认（用户要求两套都支持）：位置参数 `@p[x,y,z,r]`、`r=` / `rm=` / `c=`（`c<=0` 表示
    不限）/ `m=`（0/1/2 → 生存/创造/冒险）/ `l=` / `lm=` / `score_<objective>=`（“至少”，1.7.10 语义）。
  - 原点与范围：发送者是实体时用实体的精确坐标，否则用 `getPlayerCoordinates()`（命令方块/控制台）。`distance` /
    `x/y/z` / `dx/dy/dz` 会把选择器限制在发送者所在维度（1.20.1 的 `worldLimited`）；否则 `@a`/`@e` 遍历
    `DimensionManager.getWorlds()` 的所有已加载维度 —— 和 1.20.1 跨维度选择一致。
  - `nbt=`：值用 1.7.10 `JsonToNBT`（`/testforblock` 的语法）解析；目标实体 `writeToNBT` 之后（玩家再加
    `SelectedItem`）按 1.20.1 `NbtUtils.compareNbt(..., true)` 的规则比较：compound 部分匹配、compound 元素的
    list 无序包含（1.7.10 `NBTTagList` 没有通用下标访问，原始类型 list 只能整体相等，比 1.20.1 严格一点）。
    注意 1.7.10 指令按空格切参数，所以 `nbt={...}` 里不能有空格。
  - `scores=` 用主世界 scoreboard（`MinecraftServer#worldServerForDimension(0).getScoreboard()`，与 1.7.10
    `/scoreboard` 一致）；目标没有该 objective 的分数就算不匹配（不创建分数）。
  - `name=`：玩家名 / 自定义名精确匹配；没有自定义名的实体额外接受注册名（大小写不敏感），因为 1.7.10 没有
    en_US 的类型描述字符串可用（中文客户端下 `name=Zombie` 仍然可用）。
- **击杀语义**：`EntityLivingBase` 走 `MTKill.INSTANCE` 的 `MTKillBase` 真杀阶梯，伤害来源是独立的 MessTech `/kill`
  分支（死亡提示 `death.attack.messtech.kill`），调用者实体会记为击杀来源。这样保留护甲模组允许的 `infinity`
  类型及逐级击杀逻辑，避免原版 `outOfWorld` 伤害被装备防住；控制台等无实体来源的执行也可正常生成死亡提示。
  非生物实体（掉落物、箭、TNT、船、经验球）直接 `setDead()`，对应 1.20.1 `Entity#kill` 的 `remove(KILLED)`。成功提示按 1.20.1 分成
  `commands.kill.success.single` / `.multiple`。
- **文案**：中英 lang 都加了 `commands.kill.usage.targets`、`commands.kill.success.*` 和一组沿用 1.20.1 key
  名的 `argument.entity.*` / `argument.range.*` 解析错误。配置项在 `messtech.config.commands.override_kill`。
- **验证**：`gradlew compileJava`。

## 无线ME网络（独立 modid `gtleisure`：无线连接仓室 / 无线ME网络核心 / 无线ME网络绑定工具）

- **独立模组**：内容已迁移到 `src/main/java/com/GTLeisure`，独立 modid 为 `gtleisure`，入口 `com.GTLeisure.GTLeisure`；配置、网络通道、键位、资源、配方和 Mixin 均归 GTLeisure。MessTech 不再注册无线ME网络内容。

- 来源 GTLCore（1.20.1 GT Modern）`integration/ae2/wireless`；1.7.10 是重实现，**完整映射/契约见
  `docs/wireless-me-network.md`**，本节只记落地结论与坑。
- **v2（2026-11-24，用户要求）**：网络从「放核心时自动生成、拆核心即销毁」改成**存档级独立对象 + 手动创建/选择**，
  GUI 重做成 **Flux Networks 1.20 风格**（背景/边框/网络色/页签/网络选择/创建新网络），工具选择界面与仓室无线页签
  同风格。行为、API、NBT、lang、资源与 Flux 功能移植建议全部在 `docs/wireless-me-network.md` §9（含 §9.10 落地
  记录与偏差）；实现要点：`WirelessSavedData` 存 color/access（PRIVATE/TEAM/PUBLIC）、每人网络数上限
  `com.GTLeisure.Config.wireless.NETWORK_LIMIT_PER_PLAYER`；`WirelessNetworkRuntime` 的 `selectNetworkForCore/detachCore/
  onCoreReady` 管理每网络唯一的 `core` 槽；拆核心时网络记录/绑定保留、核心物品 NBT 记住网络并在重放时自动接回
  （方块 `getDrops` + `PENDING_DROPS`，爆炸顺序见 §9.10）；未绑定核心按 TE NBT `placedBy` 限放置者配置；GUI 贴图
  来自 Flux Networks（MIT，资产目录内有 LICENSE 副本）。**没有搬** Flux 的能量传输/成员权限/加密网络等功能，
  只搬 GUI 与网络创建/选择模型。
- 内容三件套：`WirelessNetworkCoreBlock`（普通 `BlockContainer`，meta = 朝向）+
  `WirelessNetworkCoreItemBlock` + `WirelessNetworkCoreTile`（AE2 `AENetworkTile`：只为朝向面暴露 `SMART`
  节点，`DENSE_CAPACITY`、`idlePowerUsage 0`、`validSides` = 朝向；GT 扳手旋转连接面）；`WirelessNetworkBindingTool`
  （NBT 存网络、Shift+右键改绑、Shift+左击解绑、右键空气开网络选择 GUI）；核心 GUI（改名/状态/仓室数）。
  **蹲下放置仓室自动绑定**（`WirelessToolEvents`，GTLCore `WirelessBindingToolPlacementHandler` 的移植）：
  潜行 + 手持方块物品（正在放 ME 仓室）+ 绑定工具（带已保存网络）在背包里 → 放好后延迟 2 tick/最多 10 tick 重试，
  `resolveTarget` 成功即 `bindTarget(replace=true)`。1.7.10 没有原版副手，工具在**主物品栏**里找；先记
  `Block.getBlockFromItem(held)`，只有该坐标确实变成这个方块才绑（放置失败不会误绑已有方块），延迟期间只
  `chunkExists`、不加载区块。
- **无线连接机制**：`AEApi.instance().createGridConnection(coreNode, targetNode)` = AE2 自带无线连接器
  （`TileWirelessBase.java:156`）用的同一 API；跨距离/跨维度都行，`ForgeDirection.UNKNOWN` 即不可见连接。
  仓室识别（`WirelessNetworkRuntime#isBindableTile`）= ①`IGregTechTileEntity#getMetaTileEntity()` 为
  `MTEHatch` 且 `IGridProxyable`（GT5U 全部 ME 仓室 + MessTech `MTInventoryInput*ME`）；或 ②非 `AEBaseTile` 的
  `IGridProxyable` 普通 TileEntity（MessTech 的 ThE ME 源质输入/输出仓）。AE2 自家方块（drive/interface/线缆）因继承
  `AEBaseTile` 被排除。
- `WirelessSavedData`（overworld `MapStorage`）存 frequency → 核心坐标/owner/name/成员表；成员唯一归属，
  重复按 frequency UUID 字典序确定性保留。`WirelessNetworkRuntime` 每 20 tick 维护：核心/成员区块未加载跳过
  （只 `chunkExists`，不强制加载）、成员不再是 ME 仓室即解除绑定、同网格视为已连、否则 `createGridConnection`
  （失败退避重试）。**坑**：节点区块卸载时 AE2 会自动 destroy 我们的连接（`GridNode.destroy()`），缓存里的
  `IGridConnection` 可能已死，不能无脑二次 `destroy()`——先判断仍在 `node.getConnections()` 里，不在就只清缓存。
- 权限 = 放置者 + ServerUtilities 同队（反射 `ServerUtilitiesAPI.arePlayersInSameTeam`，
  `Mods.ServerUtilities.isModLoaded()` 守卫、非硬依赖；取不到退化为仅放置者）。
- 仓室侧「无线网络页签」：mixin 注入 `MTETieredMachineBlockBaseGui#build`（GT5U 全部 ME 仓室 GUI 的公共基类），
  用 MUI2 `syncManager.syncedPanel` 挂子面板 + 同步值/同步动作；**没有自定义网络包**（MUI2 的 buildUI 两侧都会
  跑，sync value/action 自动 S2C/C2S）。MessTech 自己的 ThE ME 源质仓 GUI 不走该基类，在它的 `buildUI` 里
  直接调用 GTLeisure 的 `WirelessHatchTab.attach`。
- 来源标注：`RegistryMark`（GTLCore `gtlcore.registry.add` / `gtlcore.registry.modify` 的 1.7.10 对应）。
  **文字照抄**「由GregTech Leisure添加 / Added by GregTech Leisure」「由GregTech Leisure修改 / Modified by
  GregTech Leisure」；**颜色也照抄** GT Modern `TooltipHelper`——added 用 `RAINBOW_SLOW`（每 25 client tick 换一档）、
  modified 用 `RAINBOW`（每 5 tick），整行单色、10 色循环 `RED→GOLD→YELLOW→GREEN→AQUA→DARK_AQUA→DARK_BLUE→BLUE→
  DARK_PURPLE→LIGHT_PURPLE`。实现是 `TooltipFormattingCode`（首 tick 也前进一档，所以游戏里第一色是 GOLD，细节与
  出处见 `docs/wireless-me-network.md` §8.7）。只给**新增物品**（核心/工具）挂 added；`RegistryMark.modifiedLine()` 保留但
  **暂不挂**（ME 仓室物品不挂修改标注）。
- 配方：`WirelessRecipes`（装配机，EV，照 GTLCore `MachineRecipe.java:918-936`）。两处 1.7.10 换算：
  `wireGtHex` → `OrePrefixes.wireGt16`；GT Modern 的 `UraniumTriplatinum` 在 GT5U 不存在，用铂（Platinum）
  同档替代；AE2 件用 `definitions().blocks().wirelessHub()/quantumLink()/quantumRing()` 与
  `items().toolWirelessKit()`。
- 注册入口：`GTLeisure` → `CommonProxy#preInit` 调 `WirelessContent.preInit()`（工具物品/GUI 工厂/运行时/事件）+
  `postInit` 调 `WirelessContent.registerBlocks()`（块/ItemBlock/TE）；`completeInit` 调 `WirelessRecipes.load()`；
  配方用 `WirelessContent.coreStack()/toolStack()`；不再占用 `MTItemList`。
- **落地坑/限制**（详见 `docs/wireless-me-network.md` §8，实机反馈修复见 §8.5、§9.11-§9.12）：①核心方块物品栏图标固定
  WEST 正面、按 3D 方块渲染（**不要** `setBlockTextureName`，否则 ItemBlock 变 2D sprite；原版 3D 物品图标的固定视角
  只显示 UP/WEST/SOUTH 三面，固定 NORTH 会让正面完全看不到——2026-11-28 修复）；机壳贴图要从 GT5U 复制成
  自己的（`Textures.BlockIcons.MACHINE_EV_*` 对非 GT 方块可能为 null → 回退成半透明正面贴图）；正面 overlay 要
  烘焙到机壳 side 上（1.7.10 一个面只能一个图标）。`WirelessNetworkCoreTile#canBeRotated()` 必须是 `false`，
  否则 GT 扳手把 AE tile 当 `IOrientable` 旋转并吞掉右键。玩家放置朝向照 GT5U 仓室：
  `BaseTileEntity.getSideForPlayerPlacing`（ItemBlock#placeBlockAt）；手持绑定工具点核心时方块**不打开 GUI**、
  直接保存网络（避免 1.7.10 潜行状态同步竞态）。②`isWired` 只统计「非本 runtime 创建的连接」，否则页签会把
  无线连接误判成有线锁。③AE2 Security Terminal（通电）下 GT 仓室节点无 owner → `createGridConnection` 抛安全
  异常，绑定停在 pending 并退避重试但连不上（GTLCore 同款限制）。④绑定后再接有线不会主动断开无线连接
  （无周期性有线复查）。⑤三套 GUI 全走 MUI2 同步值/动作（工具选择键位另用 GTLeisure 自己的空网络包）；GUI 只过了 `spotlessApply build`，
  实机只验证了第一轮反馈项，页签/网络列表视觉仍待复测，视觉常量集中在 `WirelessHatchTab`/`WirelessCoreGui`
  文件顶部。
- **Baubles 饰品栏**（GTLCore Curios 专用槽的 1.7.10 对应）：绑定工具可穿进 Baubles Expanded 的自定义槽
  `wireless_connector`（GTLCore 的槽 id 与“无线连接器”名照抄）。`WirelessBaubles` 在 preInit 用
  `BaubleExpandedSlots.tryRegisterType/tryAssignSlotOfType` 注册并分配（只在 PREINITIALIZATION 接受），物品
  `WirelessNetworkBindingTool implements IBaubleExpanded` 只上报这一个类型；空槽材质必须提供在
  `assets/baubles/textures/items/empty_bauble_slot_wireless_connector.png`（Baubles 自定义槽图标固定按
  `baubles:` 命名空间 + 类型名注册，AE2 的 `empty_bauble_slot_Terminal.png` 同做法）。工具在槽里时没有右键
  交互：靠保留原描述键的 `key.messtech.wirelessNetworkPicker`（`WirelessKeyBindings` + `OpenWirelessPickerPacket`，
  默认不绑键；描述键保持不变以兼容 `options.txt`）打开网络选择界面；取用工具的路径统一走
  `WirelessToolLocator`（饰品栏 → 主手 → 背包），NBT
  改动经 `InventoryBaubles#syncSlotToClients` 回同步。**与 Baubles Expanded（`Baubles|Expanded`）是硬依赖**，
  `dependencies.gradle` 显式 `implementation(gtnhDev("Baubles-Expanded"))`，`@Mod` 依赖加
  `required-after:Baubles|Expanded`。
- **旧版自动兼容转换**：
  - `FMLMissingMappingsEvent`（`LegacyWirelessMigration#handleMissingMappings`）把旧 `MessTech:wirelessNetworkCore`（Block + ItemBlock）重映射到 `gtleisure:wireless_network_core`，旧 `MessTech:WirelessNetworkBindingTool` 重映射到 `gtleisure:wireless_network_binding_tool`。
  - 核心 TE 主 id 改为 `gtleisure:wireless_network_core`，同时通过 `GameRegistry.registerTileEntityWithAlternatives` 注册加载别名 `messtech.wirelessNetworkCore`，旧区块直接载入并在下次保存时写入新 id。
  - 存档数据主文件改为 `gtleisure_wireless_me_networks`；`WirelessSavedData.get` 首次读取旧 `messtech_wireless_me_networks` 并复制到新文件，旧文件保留作回滚备份。
  - 新 `GTLeisure.cfg` 首次生成时从旧 `MessTech.cfg` 的 `[wireless] NETWORK_LIMIT_PER_PLAYER` 复制值；键位描述键保留 `key.messtech.wirelessNetworkPicker`，`options.txt` 中已有绑定不会丢失。
  - 物品 NBT 键（`WirelessNetworkId` 等）、核心/工具逻辑、网络数据 NBT 结构与 Baubles 槽 id `wireless_connector` 均未改变。

## 超致密 AE2 内容（超致密ME控制器 / ME中子注入控制器 / 压缩线缆）

- 需求：GT 压缩机 IV、1 小时；1000× 原版控制器 → 1 个超致密控制器；64× 原版线缆 → 1 个压缩线缆（17 个 AEColor 变体全做）。
  设计/契约：docs/ultra-ae2.md；配方在 com/MessTech/common/ae2/MTUltraAeRecipes.java（itemInputsUnsafe +
  GTUtility.copyAmountUnsafe(1000, ...)，1000 输入只有多方块压缩机供得起）。
- 两个控制器方块直接 xtends BlockController / BlockCreativeEnergyController，**TE 复用 AE2 的**
  TileController / TileCreativeEnergyController（pathing/校验/能量/颜色/动画全免费）；材质用
  setBlockTextureName("appliedenergistics2:BlockController"/"appliedenergistics2:BlockCreativeEnergyController")
  复用原版；AEBaseItemBlock + ppeng.core.CreativeTab.instance。
- 频道上限两个 mixin：①MixinGridNode_ChannelCapacity 让 GridNode#getMaxChannels 对实现
  IMTChannelCapacity 的节点返回自定义值（线缆 1024 / Integer.MAX_VALUE）；②
  MixinPathingCalculation_UltraDense + MixinControllerFace_UltraDense 在包含超致密控制器的网络里把
  ControllerFace.capacity 设成 Integer.MAX_VALUE（AE2 原生每面 32）。
- 自定义 AE2 线缆 part：ItemMultiPart 是 final 且 PartCable 构造器会 cast 成 ItemMultiPart，所以 item 实现
  IPartItem（setItemBusRenderer、getSpriteNumber()==0、onItemUse → partHelper().placeBus），
  createPartFromItemStack 用 **AE2 原版线缆 stack** 作为 part 父类构造参数（材质/颜色/渲染一致），part 继承
  PartDenseCable/PartCableGlass，覆写 getItemStack()/getItemStack(PartItemStack) 返回自己的物品 stack
  （存档/掉落/WAILA 往返）。

## P2P（超导GT EU）

- `MTItemSuperconductorP2P` 是自定义 `IPartItem`，贴图复用 AE2 的 `ItemPart.P2PTunnel`。`MTPartSuperconductorP2P`
  继承 `PartP2PTunnelStatic`，独立于普通 GT EU P2P 按部件类分组连接，并实现 AE2 的 `IPartGT5Power`，由
  GT 的 `LayerIEnergyConnected` 接入电缆层。
- 输入端按各输出端接收的安培数分配电流，原样传递电压，不应用 `AEConfig.TUNNEL_POWER_LOSS`。仅激活的输出端供电，
  同一次传输回到原输入端时拒绝重入。空手右键查询输入端维度、坐标、名称和频率。
- 输出依次匹配 GT `IEnergyConnected`、IC2 `IEnergySink` 和启用 `mOutputRF` 时的 RF `IEnergyReceiver`。
  RF 沿用普通通道的过载判定，每个输出端每次至多消耗 1 A，接收设备更换时清除余量。超过 int 上限的单包 RF
  仍检查过载，无法接收时不扣安培。
- `MTBetterP2PCompat` 在加载完成时向 BetterP2P 1.4.8 注册静态通道（ID 103，占用时跳过并记录警告）。
  普通内存卡仅允许同类绑定，高级内存卡换成超导版时由 BetterP2P 扣除背包中的超导通道。
- 装配机配方为普通 GT EU P2P ×1 + HV 电路 ×4 + 熔融 HV 超导粗胚 9216 L → 本部件 ×1，HV、15 秒。
