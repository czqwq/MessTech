package com.refinedmods.refinedstorage.legacy;

import java.util.Objects;

import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.RegistryNamespaced;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;

/**
 * Legacy counterpart of ItemResource and FluidResource. Quantities live in ResourceAmount. An item with a
 * zero stack size (e.g. a GT catalyst) still identifies a resource. All tags crossing this boundary are copied.
 */
public final class RSKey implements ResourceKey {

    private final String id;
    private final Item item;
    private final int meta;
    private final NBTTagCompound tag;
    private final int hash;

    private RSKey(String id, Item item, int meta, NBTTagCompound tag) {
        this.id = id;
        this.item = item;
        this.meta = meta;
        this.tag = copy(tag);
        this.hash = 31 * (31 * id.hashCode() + (item == null ? -1 : meta)) + Objects.hashCode(this.tag);
    }

    private static NBTTagCompound copy(NBTTagCompound tag) {
        return tag == null ? null : (NBTTagCompound) tag.copy();
    }

    public static RSKey of(ItemStack stack) {
        return of(stack, Item.itemRegistry);
    }

    static RSKey of(ItemStack stack, RegistryNamespaced items) {
        if (stack == null || stack.getItem() == null || stack.stackSize < 0) return null;
        Item item = stack.getItem();
        String id = items.getNameForObject(item);
        if (id == null || id.isEmpty()) return null;
        int meta = rawDamage(stack);
        return meta < 0 ? null : new RSKey(id, item, meta, stack.getTagCompound());
    }

    private static int rawDamage(ItemStack stack) {
        // As in GTUtility.itemToInt, read the raw field. getItemDamage() may report an NBT-derived value.
        return Items.feather == null ? stack.getItemDamage() : Items.feather.getDamage(stack);
    }

    public static RSKey of(FluidStack stack) {
        if (stack == null || stack.getFluid() == null || stack.amount < 0) return null;
        String id = stack.getFluid()
            .getName();
        if (id == null || id.isEmpty() || !FluidRegistry.isFluidRegistered(id)) return null;
        return new RSKey(id, null, 0, stack.tag);
    }

    /**
     * Numeric registry ids change between worlds and vanilla ItemStack NBT truncates ids and metadata to shorts.
     * The same representation is used by disk data, ghost slots, patterns and the grid.
     */
    public NBTTagCompound write() {
        NBTTagCompound out = new NBTTagCompound();
        if (isFluid()) {
            out.setString("fluid", id);
        } else {
            out.setString("item", id);
            out.setInteger("meta", meta);
        }
        if (tag != null) out.setTag("tag", copy(tag));
        return out;
    }

    public static RSKey read(NBTTagCompound in) {
        return read(in, Item.itemRegistry);
    }

    static RSKey read(NBTTagCompound in, RegistryNamespaced items) {
        if (in == null || in.hasKey("fluid") == in.hasKey("item")) return null;
        if (in.hasKey("tag") && !in.hasKey("tag", NBT.TAG_COMPOUND)) return null;
        NBTTagCompound tag = in.hasKey("tag") ? in.getCompoundTag("tag") : null;
        if (in.hasKey("fluid", NBT.TAG_STRING)) {
            String id = in.getString("fluid");
            if (id.isEmpty() || in.hasKey("meta") || !FluidRegistry.isFluidRegistered(id)) return null;
            return new RSKey(id, null, 0, tag);
        }
        if (!in.hasKey("item", NBT.TAG_STRING) || !in.hasKey("meta", NBT.TAG_INT)) return null;
        String id = in.getString("item");
        int meta = in.getInteger("meta");
        if (meta < 0 || id.indexOf(':') <= 0 || id.endsWith(":")) return null;
        Item item = (Item) items.getObject(id);
        if (item == null) return null;
        // Resolve FML aliases once so an older name coalesces with newly inserted stacks.
        String canonical = items.getNameForObject(item);
        return canonical == null ? null : new RSKey(canonical, item, meta, tag);
    }

    public boolean isFluid() {
        return item == null;
    }

    public ItemStack item(int amount) {
        if (isFluid() || amount < 0) return null;
        ItemStack result = new ItemStack(item, amount, meta);
        result.setTagCompound(copy(tag));
        return result;
    }

    public FluidStack fluid(int amount) {
        if (!isFluid() || amount < 0) return null;
        Fluid fluid = FluidRegistry.getFluid(id);
        // Forge's three-argument constructor copies the tag.
        return fluid == null ? null : new FluidStack(fluid, amount, tag);
    }

    public int limit() {
        if (isFluid()) return FluidContainerRegistry.BUCKET_VOLUME;
        try {
            return Math.max(1, item(1).getMaxStackSize());
        } catch (RuntimeException invalidVariant) {
            // A legacy metadata variant may lack stacking rules in the current version of its mod.
            return 1;
        }
    }

    /** Exact comparison for hot inventory loops, without allocating a key and copying the stack's NBT. */
    public boolean sameItem(ItemStack stack) {
        return item != null && stack != null
            && stack.getItem() == item
            && rawDamage(stack) == meta
            && Objects.equals(tag, stack.getTagCompound());
    }

    public boolean sameFluid(FluidStack stack) {
        return isFluid() && stack != null
            && stack.getFluid() != null
            && id.equals(
                stack.getFluid()
                    .getName())
            && Objects.equals(tag, stack.tag);
    }

    public boolean matches(RSKey other, boolean fuzzy) {
        if (!fuzzy) return equals(other);
        if (other == null || isFluid() != other.isFluid() || !id.equals(other.id)) return false;
        // Durability and tags can be ignored. On 1.7.10 metadata also selects distinct ores, circuits, etc.
        return meta == other.meta || (item != null && !item.getHasSubtypes() && item.isDamageable());
    }

    public String name() {
        try {
            String display = isFluid() ? fluid(FluidContainerRegistry.BUCKET_VOLUME).getLocalizedName()
                : item(1).getDisplayName();
            return display == null || display.isEmpty() ? id : display;
        } catch (RuntimeException invalidVariant) {
            // Third-party items can lose metadata variants on upgrade. Keep the rest of the grid searchable.
            return id;
        }
    }

    public String registryName() {
        return id;
    }

    public String modId() {
        String qualified = id;
        if (isFluid()) {
            Fluid fluid = FluidRegistry.getFluid(id);
            if (fluid != null) qualified = FluidRegistry.getDefaultFluidName(fluid);
        }
        int split = qualified == null ? -1 : qualified.indexOf(':');
        return split > 0 ? qualified.substring(0, split) : "minecraft";
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof RSKey)) return false;
        RSKey other = (RSKey) obj;
        return hash == other.hash && isFluid() == other.isFluid()
            && meta == other.meta
            && id.equals(other.id)
            && Objects.equals(tag, other.tag);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return isFluid() ? "fluid:" + id : id + "@" + meta;
    }
}
