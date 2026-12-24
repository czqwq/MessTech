package com.refinedmods.refinedstorage.legacy.matrix;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.grid.GridContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.menu.RSMenuSlot;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Common container delegate for crafting and pattern grids, with no Minecraft client linkage. */
public final class GridMatrix {

    private static final String DRAFT = "PatternDraft";
    private static final int MAX_DRAFT_BYTES = 192 * 1024;
    private static final int MAX_REQUEST_BYTES = 124 * 1024;
    private static String closeBehavior = "NONE";

    final GridContainer menu;
    final RSContext context;
    final boolean pattern;
    private final ManualCrafting manual;
    private NBTBase previousTag;
    private ItemStack upper;
    private ItemStack lower;
    private boolean initialized;
    private boolean closeRequested;
    private int revision;

    MatrixDraft draft = new MatrixDraft();
    ItemStack preview;
    int x;
    int y;
    int page;
    int editing = -1;
    String digits = "";
    boolean selected;

    public GridMatrix(GridContainer menu) {
        this.menu = menu;
        this.context = menu.context;
        pattern = context.id.equals("pattern_grid");
        manual = context.id.equals("crafting_grid") ? new ManualCrafting(context) : null;
    }

    public static void configure(Configuration config) {
        closeBehavior = config.getString(
            "craftingMatrixCloseBehavior",
            "craftingGrid",
            "NONE",
            "On manually closing a crafting grid, keep ingredients in place or return them to storage or inventory.",
            new String[] { "NONE", "CLEAR_TO_NETWORK", "CLEAR_TO_INVENTORY" });
    }

    /**
     * A normal C0D close can overtake our scheduled action. Ask the server to clear and close together.
     * A second key press always uses vanilla close, even if the request was dropped or rejected.
     */
    boolean requestClose() {
        if (manual == null || closeRequested
            || !initialized
            || menu.windowId <= 0
            || context.player.openContainer != menu
            || !context.valid()) return false;
        if (!"CLEAR_TO_NETWORK".equals(closeBehavior) && !"CLEAR_TO_INVENTORY".equals(closeBehavior)) return false;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setBoolean("Inventory", "CLEAR_TO_INVENTORY".equals(closeBehavior));
        closeRequested = send("close", payload);
        return closeRequested;
    }

    boolean present() {
        return pattern || manual != null;
    }

    public boolean editingAmount() {
        return editing >= 0;
    }

    public void addSlots(int x, int y, Consumer<Slot> add) {
        this.x = x;
        this.y = y;
        if (pattern) {
            add.accept(new RSMenuSlot(context, 0, x + 145, y + 1));
            add.accept(new RSMenuSlot(context, 1, x + 145, y + 37) {

                @Override
                public void putStack(ItemStack stack) {
                    super.putStack(stack);
                    if (context.player.worldObj.isRemote || !RSPattern.encoded(stack)
                        || !context.allows(Permission.CRAFT)) return;
                    MatrixDraft copy = current();
                    if (copy.copyFrom(stack)) save(copy);
                    else rejected();
                }
            });
        } else if (manual != null) {
            for (int i = 0; i < MatrixDraft.CRAFT; i++) {
                add.accept(new RSMenuSlot(context, i, x + 19 + (i % 3) * 18, y + 1 + (i / 3) * 18));
            }
        }
    }

    private MatrixDraft current() {
        return MatrixDraft.read(context.node.data.getCompoundTag(DRAFT));
    }

    private void save(MatrixDraft state) {
        NBTTagCompound encoded = state.write();
        if (RSContainer.encodedSize(encoded) > MAX_DRAFT_BYTES) {
            rejected();
            return;
        }
        // Replace rather than mutating in place, so other open viewers notice the edit.
        context.node.data.setTag(DRAFT, encoded);
        context.node.markDirty();
    }

    public void detectChanges() {
        if (!present() || context.player.worldObj.isRemote || !context.valid()) return;
        if (pattern) {
            NBTBase tag = context.node.data.getTag(DRAFT);
            ItemStack input = context.node.getStackInSlot(0);
            ItemStack output = context.node.getStackInSlot(1);
            if (initialized && previousTag == tag
                && ItemStack.areItemStacksEqual(upper, input)
                && ItemStack.areItemStacksEqual(lower, output)) return;
            upper = ItemStack.copyItemStack(input);
            lower = ItemStack.copyItemStack(output);
            previousTag = tag;
            draft = current();
            preview = draft.preview(context.player.worldObj);
        } else {
            if (!manual.changed() && initialized) return;
            preview = manual.result();
        }
        NBTTagCompound message = new NBTTagCompound();
        if (pattern && previousTag != null) message.setTag(DRAFT, previousTag.copy());
        RSKey result = RSKey.of(preview);
        if (result != null) {
            message.setTag("Result", result.write());
            message.setInteger("Count", preview.stackSize);
        }
        message.setInteger("Revision", ++revision);
        menu.send("mt.state", message);
        initialized = true;
    }

    public boolean receive(String action, NBTTagCompound message) {
        if (!action.equals("mt.state")) return false;
        if (!present() || !context.player.worldObj.isRemote) return true;
        if (pattern) {
            MatrixDraft next = MatrixDraft.read(message.getCompoundTag(DRAFT));
            if (next.processing != draft.processing) page = 0;
            draft = next;
            editing = -1;
        }
        RSKey result = RSKey.read(message.getCompoundTag("Result"));
        preview = result == null ? null : result.item(message.getInteger("Count"));
        revision = message.getInteger("Revision");
        initialized = true;
        return true;
    }

    void send(String action) {
        send(action, new NBTTagCompound());
    }

    boolean send(String action, NBTTagCompound payload) {
        if (!present() || !context.player.worldObj.isRemote || payload == null) return false;
        payload.setInteger("Revision", revision);
        payload.setBoolean("Processing", draft.processing);
        if (RSContainer.encodedSize(payload) > MAX_REQUEST_BYTES) return false;
        menu.send("mt." + action, payload);
        return true;
    }

    public boolean transferCrafting(List<? extends List<RSKey>> alternatives, boolean max) {
        return transferCrafting(alternatives, max ? 64 : 1);
    }

    public boolean transferCrafting(List<? extends List<RSKey>> alternatives, int batches) {
        return send("recipe", MatrixTransfer.crafting(alternatives, batches));
    }

    /** Match NEI presence hints to the server's allocation. Empty and unavailable slots remain null. */
    public static RSKey[] previewIngredients(List<List<RSKey>> alternatives, ToIntFunction<RSKey> available) {
        IngredientPlan plan = IngredientPlan.choose(alternatives, available, false, false);
        return plan == null ? new RSKey[alternatives.size()] : plan.keys();
    }

    public boolean transferProcessing(List<ResourceAmount> inputs, List<ResourceAmount> outputs) {
        if (!pattern || !send("process", MatrixTransfer.processing(inputs, outputs))) return false;
        page = 0;
        return true;
    }

    public boolean action(String action, NBTTagCompound payload) {
        if (!action.startsWith("mt.")) return false;
        if (!present() || context.player.worldObj.isRemote || !context.valid()) return true;
        detectChanges();
        if (!payload.hasKey("Revision", NBT.TAG_INT)) return true;
        boolean current = payload.getInteger("Revision") == revision;
        if (manual != null && action.equals("mt.close")) {
            if (context.player.openContainer == menu) {
                if (current) manual.clear(payload.getBoolean("Inventory"));
                if (context.player.openContainer == menu) context.player.closeScreen();
            }
            return true;
        }
        if (manual != null && (action.equals("mt.store") || action.equals("mt.return"))) {
            if (current) manual.clear(action.equals("mt.return"));
        } else if (context.allows(Permission.CRAFT)) {
            if (action.equals("mt.recipe")) {
                if (current) transferRecipe(payload);
            } else if (manual != null) {
                if (current && action.equals("mt.craft")) manual.take(preview, payload.getBoolean("Quick"));
            } else if (action.equals("mt.encode")) {
                if (current) encode();
            } else if (current || action.equals("mt.cell") && payload.getBoolean("Processing") == draft.processing) {
                edit(action, payload);
            }
        }
        detectChanges();
        return true;
    }

    private void transferRecipe(NBTTagCompound payload) {
        IngredientPlan selection = new MatrixTransfer(context).select(payload);
        if (selection == null) {
            rejected();
            return;
        }
        if (manual != null) {
            manual.fill(selection);
            return;
        }
        MatrixDraft next = current();
        next.processing = false;
        for (int i = 0; i < selection.keys().length; i++) {
            RSKey key = selection.keys()[i];
            next.set(i, key == null ? null : new ResourceAmount(key, 1));
        }
        save(next);
    }

    private void edit(String action, NBTTagCompound payload) {
        MatrixDraft next = current();
        switch (action) {
            case "mt.process" -> {
                if (!new MatrixTransfer(context).setProcessing(next, payload)) {
                    rejected();
                    return;
                }
            }
            case "mt.mode" -> next.processing = !next.processing;
            case "mt.fuzzy" -> next.fuzzy = !next.fuzzy;
            case "mt.clear" -> next.clear();
            case "mt.tag" -> {
                if (!payload.hasKey("Index", NBT.TAG_INT)
                    || !next.cycleTag(payload.getInteger("Index"), payload.getBoolean("Reverse"))) return;
            }
            case "mt.cell" -> {
                if (!cell(next, payload)) {
                    rejected();
                    return;
                }
            }
            case "mt.count" -> {
                if (!payload.hasKey("Index", NBT.TAG_INT) || !payload.hasKey("Count", NBT.TAG_LONG)) return;
                int index = payload.getInteger("Index");
                ResourceAmount old = next.get(index);
                if (!next.processing || old == null) return;
                long count = payload.getLong("Count");
                if (count < 1 || count > RSPattern.limit((RSKey) old.resource())) return;
                next.set(index, new ResourceAmount(old.resource(), count));
            }
            default -> {
                return;
            }
        }
        save(next);
    }

    private boolean cell(MatrixDraft next, NBTTagCompound payload) {
        if (!payload.hasKey("Index", NBT.TAG_INT)) return false;
        int index = payload.getInteger("Index");
        if (!next.contains(index)) return false;
        if (payload.getBoolean("Clear")) {
            next.set(index, null);
            return true;
        }
        RSKey key;
        long count;
        if (payload.hasKey("Drop", NBT.TAG_COMPOUND)) {
            // NEI drag: the client supplies only a template and cannot create inventory stacks.
            key = RSKey.read(payload.getCompoundTag("Drop"));
            if (!new MatrixTransfer(context).trusted(key)) return false;
            count = payload.getLong("Count");
        } else {
            ItemStack cursor = context.player.inventory.getItemStack();
            if (cursor == null || cursor.stackSize < 1) return false;
            FluidStack fluid = next.processing && payload.getBoolean("Fluid") ? RSFluids.contained(cursor) : null;
            key = fluid == null ? RSKey.of(cursor) : RSKey.of(fluid);
            count = fluid == null ? cursor.stackSize : fluid.amount;
            if (key == null || !RSPattern.safe(key)) return false;
        }
        if (!next.processing && key.isFluid()) return false;
        count = next.processing ? Math.min(count, RSPattern.limit(key)) : 1;
        if (count <= 0) return false;
        next.set(index, new ResourceAmount(key, count));
        return true;
    }

    private void encode() {
        if (!context.allows(Permission.INSERT) || !context.allows(Permission.EXTRACT)) return;
        ItemStack existing = context.node.getStackInSlot(1);
        ItemStack blank = context.node.getStackInSlot(0);
        if (existing == null) {
            if (!RSContent.id(blank)
                .equals("pattern") || blank.stackSize < 1 || RSPattern.encoded(blank)) return;
        } else if (existing.stackSize != 1 || !RSPattern.encoded(existing)) {
            return;
        }
        ItemStack encoded = draft.encode(context.player.worldObj);
        if (encoded == null || !RSPattern.encoded(encoded)) {
            rejected();
            return;
        }
        ItemStack original = existing == null ? blank : existing;
        if (original.hasDisplayName()) encoded.setStackDisplayName(original.getDisplayName());
        if (!RSContainer.fitsVanilla(encoded)) {
            rejected();
            return;
        }
        // Editing an encoded pattern in the lower slot reuses that item. Otherwise consume
        // exactly one upper-slot pattern, only after the server has validated the whole recipe.
        if (existing == null) context.node.decrStackSize(0, 1);
        context.node.setInventorySlotContents(1, encoded);
    }

    private void rejected() {
        context.player.addChatMessage(new ChatComponentTranslation("refinedstorage.matrix.rejected"));
    }
}
