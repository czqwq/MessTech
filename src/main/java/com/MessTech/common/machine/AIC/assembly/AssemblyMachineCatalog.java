package com.MessTech.common.machine.AIC.assembly;

import java.lang.reflect.Field;
import java.util.ArrayList;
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

import appeng.util.item.AEItemStack;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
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

/** Native StructureLib material extraction, following TST's isolated material world approach. */
public final class AssemblyMachineCatalog {

    private static final Map<String, Configuration> CACHE = new HashMap<>();

    private AssemblyMachineCatalog() {}

    public record Configuration(ItemStack controller, int profile, AssemblyResources materials, List<String> pools,
        long voltage, long heat, int glassTier, IMetaTileEntity machine) {}

    private record Position(int a, int b, int c) {}

    public static Configuration configuration(ItemStack controller, int profile) {
        if (controller == null) throw new IllegalArgumentException("controller");
        if (profile < 1 || profile > 256) throw new IllegalArgumentException("profile");
        String key = controller.getUnlocalizedName() + "/" + profile;
        Configuration cached = CACHE.get(key);
        if (cached != null) return cached;
        IMetaTileEntity registered = ItemMachines.getMetaTileEntity(controller);
        if (!(registered instanceof RecipeMapWorkable workable)) throw new IllegalArgumentException("controller");
        Collection<RecipeMap<?>> maps = workable.getAvailableRecipeMaps();
        if (maps.isEmpty()) throw new IllegalArgumentException("controller");
        List<String> pools = maps.stream()
            .map(map -> map == RecipeMaps.cutterFakeRecipes ? RecipeMaps.cutterRecipes : map)
            .map(map -> map.unlocalizedName)
            .sorted()
            .toList();
        AssemblyResources bill = new AssemblyResources();
        bill.add(AEItemStack.create(registered.getStackForm(1)), 1);
        long voltage = Long.MAX_VALUE;
        IMetaTileEntity context = registered;
        if (registered instanceof MTEBasicMachine basic) {
            if (!basic.isElectric() || basic.isSteampowered())
                throw new IllegalArgumentException("Non-electric machine");
            voltage = GTValues.V[basic.mTier];
        } else if (registered instanceof MTEEnhancedMultiBlockBase) {
            context = readNativeStructure(registered, profile, bill);
        } else throw new IllegalArgumentException("structure");
        long heat = 0;
        int glass = Integer.MAX_VALUE;
        for (var resource : bill.stacks()) {
            ItemStack stack = ((appeng.api.storage.data.IAEItemStack) resource).getItemStack();
            Block block = Block.getBlockFromItem(stack.getItem());
            if (block instanceof IHeatingCoil coil) heat = Math.max(
                heat,
                coil.getCoilHeat(stack.getItemDamage())
                    .getHeat());
            Integer tier = GlassTier.getGlassBlockTier(block, stack.getItemDamage());
            if (tier != null) glass = Math.min(glass, tier);
        }
        Configuration result = new Configuration(
            registered.getStackForm(1),
            profile,
            bill,
            pools,
            voltage,
            heat,
            glass == Integer.MAX_VALUE ? 0 : glass,
            context);
        CACHE.put(key, result);
        return result;
    }

    /** Debug modules intentionally snapshot only the recipe controller and do not construct or charge a structure. */
    public static Configuration debugConfiguration(ItemStack controller, int profile) {
        if (controller == null || profile < 1 || profile > 256) throw new IllegalArgumentException("profile");
        String key = "debug/" + controller.getUnlocalizedName() + "/" + profile;
        Configuration cached = CACHE.get(key);
        if (cached != null) return cached;
        IMetaTileEntity registered = ItemMachines.getMetaTileEntity(controller);
        if (!(registered instanceof RecipeMapWorkable workable)) throw new IllegalArgumentException("controller");
        List<String> pools = workable.getAvailableRecipeMaps()
            .stream()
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
            registered);
        CACHE.put(key, result);
        return result;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static IMetaTileEntity readNativeStructure(IMetaTileEntity registered, int profile,
        AssemblyResources bill) {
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
        for (ElementAt entry : positions.values()) {
            IStructureElement element = entry.element;
            if (element == StructureUtility.isAir()) continue;
            world.block = null;
            if (element.check(context, world, 0, 128, 0)) continue;
            List<ItemStack> choices = new ArrayList<>();
            var candidates = element.getBlocksToPlace(context, world, 0, 128, 0, entry.trigger, null);
            if (candidates != null && candidates.getStacks() != null) {
                for (Object candidate : candidates.getStacks()) addNativeChoice(choices, (ItemStack) candidate);
            }
            if (candidates != null && candidates.getStacks() == null) {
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
            if (choices.isEmpty()) {
                world.block = null;
                element.placeBlock(context, world, 0, 128, 0, entry.trigger);
                addNativeChoice(choices, world.block);
            }
            if (choices.isEmpty()) throw new IllegalArgumentException(
                "No material for " + element.getClass()
                    .getName());
            ItemStack selected = choices.get(0);
            bill.add(AEItemStack.create(selected), 1);
            // Native tier setters run on this isolated controller, including glass, coils and machine casings.
            world.block = selected;
            if (!(selected.getItem() instanceof ItemMachines)) element.check(context, world, 0, 128, 0);
        }
        if (context instanceof gregtech.common.tileentities.machines.multi.MTELargeChemicalReactor) {
            ItemStack coil = null;
            for (var resource : bill.stacks()) {
                ItemStack material = ((appeng.api.storage.data.IAEItemStack) resource).getItemStack();
                if (Block.getBlockFromItem(material.getItem()) instanceof IHeatingCoil) coil = material;
            }
            if (coil == null) throw new IllegalArgumentException("Missing LCR coil");
            for (var resource : bill.stacks()) bill.add(resource, -resource.getStackSize());
            bill.add(AEItemStack.create(registered.getStackForm(1)), 1);
            bill.add(AEItemStack.create(new ItemStack(GregTechAPI.sBlockCasings8, 1, 0)), 24);
            bill.add(AEItemStack.create(new ItemStack(GregTechAPI.sBlockCasings8, 1, 1)), 1);
            bill.add(AEItemStack.create(coil), 1);
        }
        return context;
    }

    private record ElementAt(IStructureElement<?> element, ItemStack trigger) {}

    private static void addNativeChoice(List<ItemStack> choices, ItemStack stack) {
        if (stack == null || stack.getItem() == null) return;
        Block block = Block.getBlockFromItem(stack.getItem());
        if (block == Blocks.air || block != null && block.getMaterial()
            .isLiquid()) return;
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
                : configuration(controller, tag.getInteger("profile"));
            AssemblyResources paid = AssemblyResources.read(tag.getTagList("materials", 10));
            if (configuration.materials.same(paid)) return configuration;
            if (!tag.hasKey("version")) {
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
            && recipe.mEUt <= configuration.voltage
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
