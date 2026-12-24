package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.util.StatCollector;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;

import codechicken.nei.NEIClientUtils;
import codechicken.nei.recipe.GuiOverlayButton;

/** Preserve NEI's ordinary and Ctrl-click transfers. Alt-click opens a preview, never submits a job. */
final class CraftingRequestButton extends GuiOverlayButton {

    private final GridScreen.Crafting grid;
    private final Map<RSKey, Integer> requests = new LinkedHashMap<>();
    private RSKey selected;
    private int refreshAt;

    CraftingRequestButton(GridScreen.Crafting grid, GuiOverlayButton original) {
        super(grid, original.handlerRef, original.xPosition, original.yPosition);
        this.grid = grid;
    }

    private void refresh(boolean force) {
        int now = grid.mc.thePlayer.ticksExisted;
        // NEI normally invalidates its presence cache only when a recipe changes. The backing RS
        // network can change while a recipe page is open, including finishing a previous job.
        if (!force && now < refreshAt && !itemPresenceCache.isEmpty()) return;
        refreshAt = now + 5;
        itemPresenceCache.clear();
        requests.clear();
        for (ItemOverlayState state : ingredientsOverlay()) {
            if (state instanceof GridTransfer.Marker marker && marker.request != null) {
                requests.merge(marker.request, 1, Integer::sum);
            }
        }
        if (!requests.containsKey(selected)) {
            selected = requests.isEmpty() ? null
                : requests.keySet()
                    .iterator()
                    .next();
        }
    }

    @Override
    public List<String> handleTooltip(List<String> lines) {
        refresh(false);
        lines = super.handleTooltip(lines);
        if (selected != null) {
            lines.add(
                StatCollector
                    .translateToLocalFormatted("refinedstorage.nei.request", selected.name(), requests.get(selected)));
            if (requests.size() > 1) {
                lines.add(
                    StatCollector.translateToLocalFormatted(
                        "refinedstorage.nei.cycle",
                        new ArrayList<>(requests.keySet()).indexOf(selected) + 1,
                        requests.size()));
            }
        }
        return lines;
    }

    @Override
    public boolean mouseScrolled(int scroll) {
        if (!NEIClientUtils.altKey() || scroll == 0) return super.mouseScrolled(scroll);
        refresh(false);
        if (requests.size() < 2) return false;
        List<RSKey> choices = new ArrayList<>(requests.keySet());
        selected = choices.get(Math.floorMod(choices.indexOf(selected) - Integer.signum(scroll), choices.size()));
        return true;
    }

    @Override
    public void mouseReleased(int mouseX, int mouseY) {
        if (!NEIClientUtils.altKey()) {
            super.mouseReleased(mouseX, mouseY);
            return;
        }
        RSKey previous = selected;
        refresh(true);
        // Never order a different ingredient because the selected one just arrived.
        if (selected == null || previous != null && !previous.equals(selected) || grid.modal()) return;
        grid.mc.displayGuiScreen(grid);
        grid.openOrder(selected, requests.get(selected));
    }
}
