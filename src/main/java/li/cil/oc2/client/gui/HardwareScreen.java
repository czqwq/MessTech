/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.gui.MachineContainer;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.robot.RobotEntity;

@SideOnly(Side.CLIENT)
final class HardwareScreen extends MachineGui {

    private static final int CARGO_Y = MachineContainer.BOARD_Y + 73;
    private final boolean robot;
    private int toolbarButton = -1;

    HardwareScreen(MachineContainer session) {
        super(session);
        robot = session.host.robot();
        xSize = MachineContainer.PANEL_X + 176;
        ySize = 198;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        int left = guiLeft + MachineContainer.PANEL_X;
        GuiSprite.PANEL.frame(left, guiTop, 176, ySize, 8);
        drawToolbar(mouseX, mouseY);
        String title = Content.stack(robot ? "robot" : "computer")
            .getDisplayName();
        String label = fontRendererObj.trimStringToWidth(title, 82);
        String state = fontRendererObj.trimStringToWidth(status(), 155 - fontRendererObj.getStringWidth(label));
        fontRendererObj.drawString(label, left + 7, guiTop + 7, 0xD6D6D6);
        fontRendererObj
            .drawString(state, left + 169 - fontRendererObj.getStringWidth(state), guiTop + 7, statusColor());
        fontRendererObj.drawString(text("container.inventory"), left + 7, guiTop + 104, 0xAAAAAA);
        if (session.ready() && session.powered()) {
            String lock = text("gui.oc2.machine.locked");
            fontRendererObj.drawString(lock, left + 169 - fontRendererObj.getStringWidth(lock), guiTop + 104, 0x8AC1E9);
        }
        (robot ? GuiSprite.ROBOT : GuiSprite.COMPUTER)
            .draw(guiLeft + session.boardX(), guiTop + MachineContainer.BOARD_Y);
        Slot tool = session.toolSlot();
        for (Slot slot : session.inventorySlots) {
            int x = guiLeft + slot.xDisplayPosition, y = guiTop + slot.yDisplayPosition;
            GuiSprite.SLOT.draw(x - 1, y - 1);
            if (slot instanceof MachineContainer.Socket socket && !slot.getHasStack()) {
                GuiSprite.socket(socket.type)
                    .draw(x, y);
            } else if (slot == tool && !slot.getHasStack()) {
                GuiSprite.TOOL.draw(x, y);
            }
        }
        for (int i = 0; i < session.hardwareSlots(); i++) {
            GuiSprite hint = hint(i);
            if (hint == null) continue;
            Slot slot = session.getSlot(i);
            hint.draw(guiLeft + slot.xDisplayPosition - 6, guiTop + slot.yDisplayPosition - 6);
        }
        if (robot) drawCargo((RobotEntity) session.host);
    }

    private void drawCargo(RobotEntity entity) {
        int x = guiLeft + MachineContainer.CARGO_X, y = guiTop + CARGO_Y;
        int selected = entity.selectedSlot();
        if (selected >= 0 && selected < 12) {
            int tick = Math.floorMod(entity.ticksExisted, 20);
            int frame = tick / 4 * 3 + Math.min(2, tick % 4);
            GuiSprite.SELECTION.region(
                x + selected % 3 * 18,
                guiTop + MachineContainer.BOARD_Y + selected / 3 * 18,
                0,
                frame * 18,
                18,
                18);
        }
        GuiSprite.INSET.frame(x, y, 54, 8, 3);
        FluidStack fluid = session.tankContents();
        if (fluid == null || entity.tank()
            .getCapacity() <= 0) return;
        int amount = Math.min(
            52,
            Math.max(
                1,
                52 * fluid.amount
                    / entity.tank()
                        .getCapacity()));
        IIcon icon = fluid.getFluid()
            .getIcon(fluid);
        int color = fluid.getFluid()
            .getColor(fluid);
        if (icon == null) {
            drawRect(x + 1, y + 1, x + 1 + amount, y + 7, 0xFF000000 | color);
            return;
        }
        mc.getTextureManager()
            .bindTexture(TextureMap.locationBlocksTexture);
        GL11.glColor4f(((color >>> 16) & 255) / 255F, ((color >>> 8) & 255) / 255F, (color & 255) / 255F, 1);
        for (int offset = 0; offset < amount; offset += 16) {
            drawTexturedModelRectFromIcon(x + 1 + offset, y + 1, icon, Math.min(16, amount - offset), 6);
        }
        GL11.glColor4f(1, 1, 1, 1);
    }

    /** Show one hint per missing type. The Z80 board has its own RAM and boots CP/M from a floppy. */
    private GuiSprite hint(int index) {
        if (!session.ready() || session.getSlot(index)
            .getHasStack()) return null;
        if (index == 0) return GuiSprite.WARN;
        ItemStack cpu = session.getSlot(0)
            .getStack();
        if (cpu == null) return null;
        int flash = robot ? 7 : 9;
        if (index == flash) return session.hasExternalFlash() ? null : GuiSprite.WARN;
        if ("cpu_z80".equals(Content.id(cpu))) {
            return robot && index == 6 && firmware(flash, "z80") ? GuiSprite.INFO : null;
        }
        if (index == 1 && empty(2, 4)) return GuiSprite.WARN;
        if (index == 5 && (robot || empty(6, 8))) {
            return firmware(flash, "riscv") ? GuiSprite.WARN : GuiSprite.INFO;
        }
        return null;
    }

    private boolean firmware(int slot, String name) {
        MediaImages.Descriptor image = MediaImages.describe(
            Content.image(
                session.getSlot(slot)
                    .getStack()));
        return image != null && image.id.equals("oc2:block_devices/flash/" + name + ".bin");
    }

    private boolean empty(int first, int last) {
        for (int i = first; i <= last; i++) {
            if (session.getSlot(i)
                .getHasStack()) return false;
        }
        return true;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (mc.thePlayer.inventory.getItemStack() != null || toolbarTip(mouseX, mouseY)) return;
        int x = mouseX - guiLeft, y = mouseY - guiTop;
        Slot tool = session.toolSlot();
        if (tool != null && !tool.getHasStack()
            && inside(x, y, tool.xDisplayPosition - 1, tool.yDisplayPosition - 1, 18, 18)) {
            tip(mouseX, mouseY, text("gui.oc2.robot.tool"), "§7" + text("gui.oc2.robot.tool_hint"));
        } else if (inside(x, y, MachineContainer.PANEL_X + 7, 6, 162, 10)) {
            tip(mouseX, mouseY, status());
        } else if (robot && inside(x, y, MachineContainer.CARGO_X, CARGO_Y, 54, 8)) {
            FluidStack fluid = session.tankContents();
            int capacity = ((RobotEntity) session.host).tank()
                .getCapacity();
            tip(
                mouseX,
                mouseY,
                fluid == null ? text("tooltip.oc2.fluid_empty") : fluid.getLocalizedName(),
                "§7" + (fluid == null ? 0 : fluid.amount) + " / " + capacity + " mB");
        } else if (session.powered() && inside(x, y, MachineContainer.PANEL_X + 7, 103, 162, 11)) {
            tip(mouseX, mouseY, text("gui.oc2.machine.locked_hint"));
        } else {
            for (int i = 0; i < session.hardwareSlots(); i++) {
                MachineContainer.Socket socket = (MachineContainer.Socket) session.getSlot(i);
                if (socket.getHasStack()
                    || !inside(x, y, socket.xDisplayPosition - 1, socket.yDisplayPosition - 1, 18, 18)) continue;
                String type = text("gui.oc2.device_type." + socket.type);
                GuiSprite hint = hint(i);
                String info = hint == GuiSprite.INFO ? "§b" + text("tooltip.oc2.device_suggested", type)
                    : hint == GuiSprite.WARN ? "§6" + text("tooltip.oc2.device_required", type) : "";
                tip(mouseX, mouseY, type, info, session.powered() ? "§7" + text("gui.oc2.machine.locked_hint") : "");
                return;
            }
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (clickToolbar(x, y, button)) toolbarButton = button;
        else super.mouseClicked(x, y, button);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (button >= 0 && button == toolbarButton) toolbarButton = -1;
        else super.mouseMovedOrUp(x, y, button);
    }
}
