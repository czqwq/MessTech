package com.MessTech.client.nanocoretalk;

import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.function.Supplier;

import org.lwjgl.input.Keyboard;

import com.MessTech.client.nanocoretalk.TalkStore.Turn;
import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.modularui2.GTWidgetThemes;

@SideOnly(Side.CLIENT)
public final class NanoCoreTalkPanel extends ModularPanel {

    private static final String PREFIX = "machine.nanocore.talk.";
    private static final TalkClient CLIENT = new TalkClient(TalkStore.local());

    private final Input input = new Input();
    private final Terminal terminal = new Terminal();
    private final IPanelHandler settings;
    private final IPanelHandler history;
    private int revision = -1;

    public static ModularPanel create(ModularPanel parent) {
        return new NanoCoreTalkPanel(parent);
    }

    private NanoCoreTalkPanel(ModularPanel parent) {
        super("nanoCoreTalk");
        relative(parent).center()
            .size(280, 220)
            .widgetTheme("backgroundPopup");
        settings = IPanelHandler.simple(this, (main, player) -> new TalkSettingsPanel(this, CLIENT), true);
        history = IPanelHandler.simple(this, (main, player) -> new History(this), true);
        child(label("title", 8, 6, 92));
        child(button(102, 4, 58, () -> tr("new"), () -> {
            if (CLIENT.busy()) return;
            CLIENT.newChat();
            input.reset();
        }));
        child(button(162, 4, 48, () -> tr("history"), () -> open(history)));
        child(button(212, 4, 46, () -> tr("settings"), () -> open(settings)));
        child(
            ButtonWidget.panelCloseButton()
                .size(14));
        child(
            new ParentWidget<>().pos(6, 24)
                .size(268, 150)
                .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
                .child(
                    terminal.pos(4, 4)
                        .size(260, 142)));
        child(
            button(
                6,
                177,
                92,
                () -> tr("effort") + " " + effortName(CLIENT.effort),
                () -> CLIENT.effort = CLIENT.settings.next(CLIENT.effort)));
        child(new TextWidget<>(IKey.dynamic(() -> {
            if (!CLIENT.settings.valid()) return tr("setup");
            return (CLIENT.settings.responses ? "Responses" : "Chat") + " / " + shorten(CLIENT.settings.model, 16);
        })).pos(103, 178)
            .size(128, 14)
            .scale(0.8f));
        child(
            button(
                233,
                177,
                41,
                () -> tr("retry"),
                () -> { if (CLIENT.retryable()) CLIENT.send(CLIENT.chat.last().question); })
                    .setEnabledIf(widget -> CLIENT.retryable()));
        child(
            input.pos(6, 196)
                .size(225, 17));
        child(button(233, 196, 41, () -> CLIENT.busy() ? "..." : tr("send"), input::submit));
    }

    private static void open(IPanelHandler handler) {
        if (CLIENT.busy() || handler.isPanelOpen()) return;
        handler.deleteCachedPanel();
        handler.openPanel();
    }

    @Override
    public boolean disablePanelsBelow() {
        return true;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        CLIENT.poll();
        if (revision == CLIENT.revision) return;
        revision = CLIENT.revision;
        terminal.removeAll();
        if (CLIENT.chat.turns.isEmpty()) {
            terminal.line(tr("welcome"), Color.LIME.main, false);
            terminal.line(tr("hint"), Color.WHITE.main, false);
        }
        for (Turn turn : CLIENT.chat.turns) {
            terminal.line(turn.question, Color.WHITE.main, true);
            if (turn.answer != null) terminal.line(turn.answer, Color.CYAN.main, false);
        }
        if (!CLIENT.notice.isEmpty()) {
            terminal.line(translateToLocalFormatted(PREFIX + CLIENT.notice, CLIENT.status), Color.LIME.main, false);
        }
        terminal.scroll = true;
    }

    static String tr(String key) {
        return translateToLocal(PREFIX + key);
    }

    static String effortName(String level) {
        return TalkSettings.AUTO.equals(level) ? tr("auto") : level;
    }

    static TextWidget<?> label(String key, int x, int y, int width) {
        return new TextWidget<>(IKey.lang(PREFIX + key)).pos(x, y)
            .size(width, 12)
            .scale(0.85f);
    }

    static ButtonWidget<?> button(int x, int y, int width, Supplier<String> text, Runnable action) {
        return button(width, text, action).pos(x, y);
    }

    private static ButtonWidget<?> button(int width, Supplier<String> text, Runnable action) {
        return new ButtonWidget<>().size(width, 16)
            .overlay(
                IKey.dynamic(text)
                    .scale(0.8f))
            .onMousePressed(mouse -> {
                if (mouse != 0) return false;
                action.run();
                return true;
            });
    }

    private static String shorten(String text, int limit) {
        String clean = text.replace('§', ' ')
            .replace('\n', ' ');
        return clean.length() > limit ? clean.substring(0, limit) + "..." : clean;
    }

    private final class Input extends TextFieldWidget {

        Input() {
            setMaxLength(8192);
            setFocusOnGuiOpen(false);
            setTooltipOverride(true);
            hintText(tr("input"));
        }

        @Override
        public Result onKeyPressed(char character, int keyCode) {
            if (isFocused() && (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER)) {
                submit();
                return Result.SUCCESS;
            }
            return super.onKeyPressed(character, keyCode);
        }

        void reset() {
            handler.clear();
            getStringValue().setStringValue("");
        }

        void submit() {
            String text = getText().trim();
            if ("exit".equalsIgnoreCase(text)) {
                reset();
                NanoCoreTalkPanel.this.closeIfOpen();
            } else if (CLIENT.send(text)) {
                reset();
            }
        }
    }

    /** Mirrors GT5U's private NAC TerminalTextListWidget without its synchronized talk toggle. */
    private static final class Terminal extends ListWidget<IWidget, Terminal> {

        boolean scroll;

        Terminal() {
            childSeparator(
                IDrawable.EMPTY.asIcon()
                    .height(2));
        }

        void line(String text, int color, boolean player) {
            // Vanilla's font renderer wraps recursively. Bound each call even for long model output.
            String clean = text.replace('§', ' ')
                .replace("\r", "");
            for (int start = 0; start < clean.length();) {
                int end = Math.min(start + 1024, clean.length());
                if (end < clean.length()) {
                    int split = clean.lastIndexOf('\n', end - 1);
                    if (split > start + 512) end = split + 1;
                    if (Character.isHighSurrogate(clean.charAt(end - 1))) end--;
                }
                child(
                    new TextWidget<>(clean.substring(start, end)).width(250)
                        .color(color)
                        .textAlign(player ? Alignment.TopRight : Alignment.TopLeft));
                start = end;
            }
        }

        @Override
        public void postResize() {
            super.postResize();
            if (scroll) {
                getScrollData().scrollTo(getScrollArea(), getScrollData().getScrollSize());
                scroll = false;
            }
        }
    }

    private static final class History extends ModularPanel {

        private final ListWidget<IWidget, ?> rows = new ListWidget<>();
        private List<Path> files;
        private int page;
        private String error = "";

        History(NanoCoreTalkPanel owner) {
            super("nanoCoreHistory");
            relative(owner).center()
                .size(266, 202)
                .widgetTheme("backgroundPopup");
            child(label("history", 8, 6, 180));
            child(
                ButtonWidget.panelCloseButton()
                    .size(14));
            child(
                rows.pos(8, 24)
                    .size(250, 144));
            child(
                new TextWidget<>(IKey.dynamic(() -> error)).pos(8, 173)
                    .size(166, 18)
                    .scale(0.8f));
            child(button(180, 174, 36, () -> "<", () -> { if (page > 0) show(owner, page - 1); }));
            child(
                button(
                    220,
                    174,
                    36,
                    () -> ">",
                    () -> { if (files != null && (page + 1) * 8 < files.size()) show(owner, page + 1); }));
            try {
                files = CLIENT.store.history();
                show(owner, 0);
            } catch (IOException | RuntimeException failure) {
                error = tr("storage");
            }
        }

        private void show(NanoCoreTalkPanel owner, int index) {
            page = index;
            error = files.isEmpty() ? tr("empty") : (page + 1) + " / " + ((files.size() + 7) / 8);
            rows.removeAll();
            SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm");
            for (int i = page * 8; i < Math.min(files.size(), page * 8 + 8); i++) {
                Path file = files.get(i);
                try {
                    String title = date.format(
                        new Date(
                            file.toFile()
                                .lastModified()))
                        + "   "
                        + shorten(CLIENT.store.load(file).turns.get(0).question, 18);
                    rows.child(button(242, () -> title, () -> {
                        try {
                            CLIENT.restore(file);
                            owner.input.reset();
                            closeIfOpen();
                        } catch (IOException failure) {
                            error = tr("storage");
                        }
                    }));
                } catch (IOException failure) {
                    rows.child(new TextWidget<>(tr("storage")).height(16));
                }
            }
        }

        @Override
        public boolean disablePanelsBelow() {
            return true;
        }
    }
}
