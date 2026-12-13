package com.MessTech.common.machine.AIC.assembly;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.MessTech.common.items.MTItemProcessingModule;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;
import com.gtnewhorizon.structurelib.structure.StructureUtility;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import goodgenerator.blocks.tileEntity.MTEPreciseAssembler;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.IHeatingCoil;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.RecipeMapWorkable;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTEEnhancedMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GlassTier;
import gregtech.common.GTDummyWorld;
import gregtech.common.blocks.ItemMachines;
import gregtech.common.tileentities.machines.multi.MTEIndustrialLaserEngraver;
import gregtech.common.tileentities.machines.multi.MTEIndustrialMacerator;
import gregtech.common.tileentities.machines.multi.MTELargeChemicalReactor;
import gregtech.common.tileentities.machines.multi.MTESpinmatron;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;
import kubatech.tileentity.gregtech.multiblock.MTEIndustrialArcFurnace;

/** Native StructureLib material extraction, following TST's isolated material world approach. */
public final class AssemblyMachineCatalog {

    private static final Map<ConfigurationKey, Configuration> CACHE = new HashMap<>();
    private static final Map<ConfigurationKey, AssemblyStructureBill> SHAPES = new HashMap<>();

    private AssemblyMachineCatalog() {}

    public record Configuration(ItemStack controller, int profile, AssemblyResources materials, List<String> pools,
        long voltage, long heat, int glassTier, IMetaTileEntity machine, List<Integer> selection,
        List<Integer> groupSizes, List<ItemStack> selectedItems) {

        public int[] choices() {
            return selection.stream()
                .mapToInt(Integer::intValue)
                .toArray();
        }

        public Configuration cycle(int group, int direction) {
            int[] next = choices();
            int size = groupSizes.get(group);
            for (int i = 1; i < size; i++) {
                next[group] = Math.floorMod(next[group] + direction, size);
                try {
                    return configuration(controller, profile, next);
                } catch (IllegalArgumentException incompatible) {
                    // A glass tier may be too low for the selected laser source.
                }
            }
            return this;
        }
    }

    private record Position(int a, int b, int c) {}

    // Replacement machines can share their predecessor's localization name, but never its registered ID.
    private record ConfigurationKey(int machineId, int profile, boolean debug, List<Integer> selection) {}

    public static synchronized Configuration configuration(ItemStack controller, int profile, int... choices) {
        if (controller == null) throw new IllegalArgumentException("controller");
        if (profile < 1 || profile > 256) throw new IllegalArgumentException("profile");
        IMetaTileEntity registered = ItemMachines.getMetaTileEntity(controller);
        if (!(registered instanceof RecipeMapWorkable workable)) throw new IllegalArgumentException("controller");
        ConfigurationKey shape = new ConfigurationKey(controller.getItemDamage(), profile, false, List.of());
        List<Integer> selection = Arrays.stream(choices)
            .boxed()
            .toList();
        ConfigurationKey key = selection.isEmpty() ? shape
            : new ConfigurationKey(controller.getItemDamage(), profile, false, selection);
        Configuration cached = CACHE.get(key);
        if (cached != null) return cached;
        Collection<RecipeMap<?>> maps = availableMaps(registered, workable);
        if (maps.isEmpty()) throw new IllegalArgumentException("controller");
        List<String> pools = maps.stream()
            .map(map -> map == RecipeMaps.cutterFakeRecipes ? RecipeMaps.cutterRecipes : map)
            .map(map -> map.unlocalizedName)
            .sorted()
            .toList();
        AssemblyStructureBill structure = SHAPES.computeIfAbsent(shape, ignored -> {
            AssemblyStructureBill captured = new AssemblyStructureBill(registered);
            if (registered instanceof MTEBasicMachine basic) {
                if (!basic.isElectric() || basic.isSteampowered())
                    throw new IllegalArgumentException("Non-electric machine");
            } else if (registered instanceof MTEEnhancedMultiBlockBase) {
                readNativeStructure(registered, profile, captured);
                captured.finish(profile);
            } else throw new IllegalArgumentException("structure");
            return captured;
        });
        List<Integer> sizes = structure.sizes();
        if (selection.isEmpty()) selection = java.util.Collections.nCopies(sizes.size(), 0);
        if (selection.size() != sizes.size()) throw new IllegalArgumentException("groups");
        for (int i = 0; i < sizes.size(); i++) {
            if (selection.get(i) < 0 || selection.get(i) >= sizes.get(i)) throw new IllegalArgumentException("choice");
        }
        if (!key.selection.isEmpty() && selection.stream()
            .allMatch(i -> i == 0)) return configuration(controller, profile);
        AssemblyResources bill = structure.select(selection);
        long heat = 0;
        int glass = Integer.MAX_VALUE;
        for (var resource : bill.stacks()) {
            ItemStack stack = ((IAEItemStack) resource).getItemStack();
            Block block = Block.getBlockFromItem(stack.getItem());
            if (block instanceof IHeatingCoil coil) heat = Math.max(
                heat,
                coil.getCoilHeat(stack.getItemDamage())
                    .getHeat());
            Integer tier = GlassTier.getGlassBlockTier(block, stack.getItemDamage());
            if (tier != null) glass = Math.min(glass, tier);
        }
        if (glass == Integer.MAX_VALUE) glass = 0;
        long voltage = registered instanceof MTEBasicMachine basic ? GTValues.V[basic.mTier]
            : structure.voltage(bill, glass);
        Configuration result = new Configuration(
            registered.getStackForm(1),
            profile,
            bill,
            pools,
            voltage,
            heat,
            glass,
            registered,
            selection,
            sizes,
            structure.selectedItems(selection));
        CACHE.put(key, result);
        return result;
    }

    private static Collection<RecipeMap<?>> availableMaps(IMetaTileEntity machine, RecipeMapWorkable workable) {
        Collection<RecipeMap<?>> maps = workable.getAvailableRecipeMaps();
        if (machine instanceof MTEIndustrialArcFurnace) return maps.stream()
            .filter(map -> map == RecipeMaps.arcFurnaceRecipes)
            .toList();
        return maps;
    }

    /** Debug modules intentionally snapshot only the recipe controller and do not construct or charge a structure. */
    public static synchronized Configuration debugConfiguration(ItemStack controller, int profile) {
        if (controller == null || profile < 1 || profile > 256) throw new IllegalArgumentException("profile");
        IMetaTileEntity registered = ItemMachines.getMetaTileEntity(controller);
        if (!(registered instanceof RecipeMapWorkable workable)) throw new IllegalArgumentException("controller");
        ConfigurationKey key = new ConfigurationKey(controller.getItemDamage(), profile, true, List.of());
        Configuration cached = CACHE.get(key);
        if (cached != null) return cached;
        List<String> pools = availableMaps(registered, workable).stream()
            .map(map -> map == RecipeMaps.cutterFakeRecipes ? RecipeMaps.cutterRecipes : map)
            .map(map -> map.unlocalizedName)
            .distinct()
            .sorted()
            .toList();
        if (pools.isEmpty()) throw new IllegalArgumentException("controller");
        AssemblyResources materials = new AssemblyResources();
        materials.add(AEItemStack.create(registered.getStackForm(1)), 1);
        Configuration result = new Configuration(
            registered.getStackForm(1),
            profile,
            materials,
            pools,
            Long.MAX_VALUE,
            Integer.MAX_VALUE,
            Integer.MAX_VALUE,
            registered,
            List.of(),
            List.of(),
            List.of());
        CACHE.put(key, result);
        return result;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void readNativeStructure(IMetaTileEntity registered, int profile, AssemblyStructureBill bill) {
        MaterialWorld world = new MaterialWorld();
        BaseMetaTileEntity base = new BaseMetaTileEntity();
        base.setWorldObj(world);
        base.yCoord = 128;
        MTEEnhancedMultiBlockBase context = (MTEEnhancedMultiBlockBase) registered.newMetaEntity(base);
        context.setBaseMetaTileEntity(base);
        base.setMetaTileEntity(context);
        base.setMetaTileID(
            (short) registered.getStackForm(1)
                .getItemDamage());
        List<AssemblyStructureCapture.Piece> pieces = AssemblyStructureCapture
            .capture(context, registered.getStackForm(profile));
        Map<Position, ElementAt> positions = new LinkedHashMap<>();
        for (var piece : pieces) {
            int a = -piece.a();
            int b = -piece.b();
            int c = -piece.c();
            for (IStructureElement element : (IStructureElement[]) context.getStructureDefinition()
                .getStructureFor(piece.name())) {
                if (element.isNavigating()) {
                    a = (element.resetA() ? -piece.a() : a) + element.getStepA();
                    b = (element.resetB() ? -piece.b() : b) + element.getStepB();
                    c = (element.resetC() ? -piece.c() : c) + element.getStepC();
                } else {
                    positions.put(new Position(a++, b, c), new ElementAt(element, piece.trigger()));
                }
            }
        }
        // Probe each element/trigger once per shape. A large structure can contain thousands of identical blocks.
        Map<ElementAt, Integer> counts = new LinkedHashMap<>();
        for (ElementAt entry : positions.values()) counts.merge(entry, 1, Math::addExact);
        boolean lcr = registered instanceof MTELargeChemicalReactor;
        int spinmatronRotorHatches = 0;
        int arcElectrodeHatches = 0;
        int arcDetectorHatches = 0;
        for (var counted : counts.entrySet()) {
            ElementAt entry = counted.getKey();
            IStructureElement element = entry.element;
            if (element == StructureUtility.isAir()) continue;
            world.block = null;
            if (element.check(context, world, 0, 128, 0)) continue;
            List<ItemStack> choices = new ArrayList<>();
            var candidates = element.getBlocksToPlace(context, world, 0, 128, 0, entry.trigger, null);
            if (candidates != null && candidates.getStacks() != null) {
                for (Object candidate : candidates.getStacks()) addNativeChoice(choices, (ItemStack) candidate);
            }
            if (registered instanceof MTESpinmatron) {
                ItemStack rotorAssembly = GregtechItemList.Hatch_Turbine_Rotor.get(1);
                boolean accepted = choices.stream()
                    .anyMatch(choice -> sameMaterial(choice, rotorAssembly))
                    || candidates != null && candidates.getPredicate() != null
                        && candidates.getPredicate()
                            .test(rotorAssembly);
                if (accepted) {
                    bill.group(List.of(rotorAssembly), counted.getValue());
                    spinmatronRotorHatches = Math.addExact(spinmatronRotorHatches, counted.getValue());
                    continue;
                }
            }
            if (registered instanceof MTEIndustrialArcFurnace) {
                ItemStack electrode = kubatech.api.enums.ItemList.ElectrodeHatch.get(1);
                ItemStack detector = kubatech.api.enums.ItemList.ElectrodeDetectorHatch.get(1);
                boolean electrodeAccepted = choices.stream()
                    .anyMatch(choice -> sameMaterial(choice, electrode))
                    || candidates != null && candidates.getPredicate() != null
                        && candidates.getPredicate()
                            .test(electrode);
                boolean detectorAccepted = choices.stream()
                    .anyMatch(choice -> sameMaterial(choice, detector))
                    || candidates != null && candidates.getPredicate() != null
                        && candidates.getPredicate()
                            .test(detector);
                if (electrodeAccepted || detectorAccepted) {
                    int matched = (electrodeAccepted ? 1 : 0) + (detectorAccepted ? 1 : 0);
                    if (matched != counted.getValue()) throw new IllegalArgumentException("Arc furnace hatch count");
                    if (electrodeAccepted) {
                        bill.group(List.of(electrode), 1);
                        arcElectrodeHatches = Math.addExact(arcElectrodeHatches, 1);
                    }
                    if (detectorAccepted) {
                        bill.group(List.of(detector), 1);
                        arcDetectorHatches = Math.addExact(arcDetectorHatches, 1);
                    }
                    continue;
                }
            }
            if (choices.isEmpty() && candidates != null && candidates.getPredicate() != null) {
                if (bill.exclusive()) {
                    for (int i = 1; i < counted.getValue(); i++) bill.exclusive();
                    continue;
                }
                if (candidates.getStacks() == null) {
                    for (IMetaTileEntity machine : GregTechAPI.METATILEENTITIES) {
                        if (!(machine instanceof gregtech.api.metatileentity.implementations.MTEHatch)) continue;
                        ItemStack hatch = machine.getStackForm(1);
                        if (candidates.getPredicate()
                            .test(hatch)) {
                            choices.add(hatch);
                            break;
                        }
                    }
                }
            }
            if (choices.isEmpty()) {
                world.block = null;
                element.placeBlock(context, world, 0, 128, 0, entry.trigger);
                if (world.block != null && world.getBlock(0, 128, 0)
                    .getMaterial()
                    .isLiquid()) continue;
                addNativeChoice(choices, world.block);
            }
            if (choices.isEmpty()) throw new IllegalArgumentException(
                "No material for " + element.getClass()
                    .getName());
            // The shape comes only from construct(profile). Probe native material channels independently of its size.
            if (!(choices.get(0)
                .getItem() instanceof ItemMachines)) {
                for (int tier = 1; tier <= 16; tier++) {
                    ItemStack trigger = entry.trigger.copy();
                    trigger.stackSize = tier;
                    try {
                        var variants = element.getBlocksToPlace(context, world, 0, 128, 0, trigger, null);
                        if (variants != null && variants.getStacks() != null) {
                            for (Object variant : variants.getStacks()) addNativeChoice(choices, (ItemStack) variant);
                        }
                    } catch (IllegalArgumentException | IndexOutOfBoundsException unsupportedTier) {
                        // Some native elements reject hints above their last tier instead of clamping them.
                    }
                }
            }
            if (lcr) {
                choices.removeIf(stack -> !(Block.getBlockFromItem(stack.getItem()) instanceof IHeatingCoil));
                if (!choices.isEmpty()) {
                    bill.group(choices, 1);
                    bill.group(List.of(new ItemStack(GregTechAPI.sBlockCasings8, 1, 0)), 24);
                    bill.group(List.of(new ItemStack(GregTechAPI.sBlockCasings8, 1, 1)), 1);
                    return;
                }
                continue;
            }
            if (registered instanceof MTEIndustrialMacerator) {
                var other = profile >= 2 ? gregtech.api.casing.Casings.StableTitaniumMachineCasing
                    : gregtech.api.casing.Casings.MacerationStackCasing;
                choices.removeIf(
                    stack -> Block.getBlockFromItem(stack.getItem()) == other.getBlock()
                        && stack.getItemDamage() == other.getBlockMeta());
            }
            if (registered instanceof MTEPreciseAssembler || registered instanceof MTEIndustrialLaserEngraver) {
                int minimum = registered instanceof MTEPreciseAssembler ? VoltageIndex.EV : VoltageIndex.IV;
                choices.removeIf(stack -> {
                    Integer tier = GlassTier
                        .getGlassBlockTier(Block.getBlockFromItem(stack.getItem()), stack.getItemDamage());
                    return tier != null && tier < minimum;
                });
            }
            bill.group(choices, counted.getValue());
        }
        if (lcr) throw new IllegalArgumentException("Missing LCR coil");
        if (registered instanceof MTESpinmatron && spinmatronRotorHatches != 8)
            throw new IllegalArgumentException("Rotor assembly hatches");
        if (registered instanceof MTEIndustrialArcFurnace && (arcElectrodeHatches != 1 || arcDetectorHatches != 1))
            throw new IllegalArgumentException("Electrode hatches");
    }

    private static boolean sameMaterial(ItemStack first, ItemStack second) {
        return first.isItemEqual(second) && ItemStack.areItemStackTagsEqual(first, second);
    }

    private record ElementAt(IStructureElement<?> element, ItemStack trigger) {}

    private static void addNativeChoice(List<ItemStack> choices, ItemStack stack) {
        if (stack == null || stack.getItem() == null) return;
        Block block = Block.getBlockFromItem(stack.getItem());
        if (block == Blocks.air || block != null && block.getMaterial()
            .isLiquid()) return;
        for (ItemStack previous : choices)
            if (previous.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(previous, stack)) return;
        ItemStack copy = stack.copy();
        copy.stackSize = 1;
        choices.add(copy);
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static void readStructure(IMetaTileEntity registered, int profile, AssemblyResources bill) {
        try {
            MaterialWorld world = new MaterialWorld();
            BaseMetaTileEntity base = new BaseMetaTileEntity();
            base.setWorldObj(world);
            base.yCoord = 128;
            MTEEnhancedMultiBlockBase context = (MTEEnhancedMultiBlockBase) registered.newMetaEntity(base);
            context.setBaseMetaTileEntity(base);
            base.setMetaTileEntity(context);
            base.setMetaTileID(
                (short) registered.getStackForm(1)
                    .getItemDamage());
            var definition = context.getStructureDefinition();
            if (!(definition instanceof StructureDefinition)) throw new IllegalArgumentException("structure");
            Field field = StructureDefinition.class.getDeclaredField("structures");
            field.setAccessible(true);
            Map<String, ?> pieces = (Map<String, ?>) field.get(definition);
            // Multi-piece/repeating machines need a layout adapter to pay every segment exactly.
            if (pieces.size() != 1) throw new IllegalArgumentException("structure");
            String piece = pieces.keySet()
                .iterator()
                .next();
            ItemStack trigger = registered.getStackForm(Math.max(1, profile));
            for (IStructureElement element : (IStructureElement[]) definition.getStructureFor(piece)) {
                if (element.isNavigating() || element == StructureUtility.isAir()) continue;
                world.block = null;
                if (element.check(context, world, 0, 128, 0)) continue;
                List<ItemStack> choices = new ArrayList<>();
                var candidates = element.getBlocksToPlace(context, world, 0, 128, 0, trigger, null);
                if (candidates != null && candidates.getStacks() != null) {
                    for (Object candidate : candidates.getStacks()) addChoice(choices, (ItemStack) candidate);
                }
                world.block = null;
                element.placeBlock(context, world, 0, 128, 0, trigger);
                // placeBlock selects the requested native coil/glass/casing tier.
                if (world.block != null) {
                    choices.clear();
                    addChoice(choices, world.block);
                }
                if (choices.isEmpty()) throw new IllegalArgumentException("structure");
                bill.add(AEItemStack.create(choices.get(0)), 1);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalArgumentException("structure", error);
        }
    }

    private static void addChoice(List<ItemStack> choices, ItemStack stack) {
        if (stack == null || stack.getItem() == null || stack.getItem() instanceof ItemMachines) return;
        Block block = Block.getBlockFromItem(stack.getItem());
        if (block == Blocks.air || block != null && block.getMaterial()
            .isLiquid()) return;
        ItemStack copy = stack.copy();
        copy.stackSize = 1;
        choices.add(copy);
    }

    public static Configuration resolve(ItemStack module) {
        if (!MTItemProcessingModule.isPacked(module)) return null;
        NBTTagCompound tag = module.getTagCompound()
            .getCompoundTag("assembly");
        try {
            ItemStack controller = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("controller"));
            Configuration configuration = MTItemProcessingModule.isDebug(module)
                ? debugConfiguration(controller, tag.getInteger("profile"))
                : configuration(controller, tag.getInteger("profile"), tag.getIntArray("choices"));
            AssemblyResources paid = AssemblyResources.read(tag.getTagList("materials", 10));
            if (configuration.materials.same(paid)) return configuration;
            if (!tag.hasKey("version") && !tag.hasKey("choices") && !MTItemProcessingModule.isDebug(module)) {
                // The legacy single-piece reader never charged hatches or controller upgrades. Do not grant them
                // implicitly merely because the old bare shell still matches.
                for (var resource : configuration.materials.stacks()) {
                    ItemStack item = ((IAEItemStack) resource).getItemStack();
                    if ((item.getItem() instanceof ItemMachines
                        || !(item.getItem() instanceof net.minecraft.item.ItemBlock))
                        && paid.amount(resource) < resource.getStackSize()) return null;
                }
                AssemblyResources legacy = new AssemblyResources();
                legacy.add(AEItemStack.create(configuration.controller()), 1);
                IMetaTileEntity machine = ItemMachines.getMetaTileEntity(configuration.controller());
                if (machine instanceof MTEEnhancedMultiBlockBase)
                    readStructure(machine, configuration.profile(), legacy);
                if (legacy.same(paid)) return configuration;
            }
            return null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    public static boolean permits(ItemStack module, String pool, GTRecipe recipe) {
        Configuration configuration = resolve(module);
        if (MTItemProcessingModule.isDebug(module)) return configuration != null && configuration.pools.contains(pool)
            && AssemblyRecipeConditions.permitsDebug(recipe);
        return configuration != null && configuration.pools.contains(pool)
            && AssemblyRecipeConditions.permits(configuration, pool, recipe);
    }

    private static final class MaterialWorld extends GTDummyWorld {

        private ItemStack block;

        @Override
        public boolean blockExists(int x, int y, int z) {
            return true;
        }

        @Override
        public boolean setBlock(int x, int y, int z, Block value, int meta, int flags) {
            block = value == Blocks.air ? null : new ItemStack(value, 1, meta);
            return true;
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            return block == null ? Blocks.air : Block.getBlockFromItem(block.getItem());
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            return block == null ? 0 : block.getItemDamage();
        }
    }
}
