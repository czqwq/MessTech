package com.MessTech.client.nanocoretalk;

import static com.MessTech.client.nanocoretalk.NanoCoreTalkPanel.button;
import static com.MessTech.client.nanocoretalk.NanoCoreTalkPanel.effortName;
import static com.MessTech.client.nanocoretalk.NanoCoreTalkPanel.label;
import static com.MessTech.client.nanocoretalk.NanoCoreTalkPanel.tr;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.Interactable;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.StringValue;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldRenderer;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

final class TalkSettingsPanel extends ModularPanel {

    private final TalkSettings draft;
    private final TextFieldWidget url;
    private final SecretField key = new SecretField();
    private final TextFieldWidget model;
    private String message = tr("privacy");

    TalkSettingsPanel(ModularPanel parent, TalkClient client) {
        super("nanoCoreSettings");
        relative(parent).center()
            .size(280, 220)
            .widgetTheme("backgroundPopup");
        draft = new TalkSettings(client.settings);
        child(label("settingsTitle", 8, 6, 245));
        child(
            ButtonWidget.panelCloseButton()
                .size(14));

        url = field("url", 23, draft.baseUrl, 1024);
        url.hintText("https://api.openai.com/v1");
        child(label("key", 8, 46, 62));
        child(
            key.pos(72, 43)
                .size(152, 16)
                .hintText(tr(draft.apiKey.isEmpty() ? "optional" : "keep")));
        child(button(226, 43, 46, () -> tr("clear"), () -> {
            key.reset();
            draft.apiKey = "";
        }));
        model = field("model", 63, draft.model, 160);
        child(
            button(
                8,
                84,
                144,
                () -> tr("protocol") + (draft.responses ? " Responses" : " Chat"),
                () -> draft.responses = !draft.responses));
        child(
            button(
                154,
                84,
                118,
                () -> tr("cache") + " " + tr(draft.cache ? "on" : "off"),
                () -> draft.cache = !draft.cache));
        child(label("levels", 8, 104, 264));
        for (int i = 0; i < TalkSettings.LEVELS.size(); i++) {
            String level = TalkSettings.LEVELS.get(i);
            child(
                button(
                    8 + 67 * (i % 4),
                    118 + 18 * (i / 4),
                    63,
                    () -> (draft.levels.contains(level) ? "[x] " : "[ ] ") + level,
                    () -> draft.toggle(level)));
        }
        child(
            button(
                8,
                157,
                170,
                () -> tr("default") + " " + effortName(draft.defaultEffort),
                () -> draft.defaultEffort = draft.next(draft.defaultEffort)));
        child(button(182, 157, 90, () -> tr("save"), () -> save(client)));
        child(
            new TextWidget<>(IKey.dynamic(() -> message)).pos(8, 178)
                .size(264, 36)
                .scale(0.8f));
    }

    private TextFieldWidget field(String name, int y, String value, int max) {
        child(label(name, 8, y + 3, 62));
        TextFieldWidget field = new TextFieldWidget().value(new StringValue(value))
            .setTooltipOverride(true)
            .setMaxLength(max)
            .pos(72, y)
            .size(200, 16);
        child(field);
        return field;
    }

    private void save(TalkClient client) {
        String replacement = key.getText()
            .trim();
        String address = url.getText()
            .trim();
        if (!address.equals(client.settings.baseUrl) && !draft.apiKey.isEmpty() && replacement.isEmpty()) {
            message = tr("reenter");
            return;
        }
        TalkSettings saved = new TalkSettings(draft);
        saved.baseUrl = address;
        saved.model = model.getText()
            .trim();
        if (!replacement.isEmpty()) saved.apiKey = replacement;
        if (!saved.valid()) {
            message = tr("invalid");
            return;
        }
        try {
            client.configure(saved);
            key.reset();
            closeIfOpen();
        } catch (IOException | RuntimeException failure) {
            message = tr("storage");
        }
    }

    @Override
    public boolean disablePanelsBelow() {
        return true;
    }

    /** Never seed the text handler with a saved key. Mask new input including selection and hover. */
    private static final class SecretField extends TextFieldWidget {

        SecretField() {
            setTooltipOverride(true);
            setMaxLength(4096);
            renderer = new TextFieldRenderer(handler) {

                @Override
                public List<Line> measureLines(List<String> lines) {
                    if (lines.isEmpty()) return Collections.emptyList();
                    String mask = new String(
                        new char[lines.get(0)
                            .length()]).replace('\0', '*');
                    return super.measureLines(Collections.singletonList(mask));
                }
            };
            handler.setRenderer(renderer);
        }

        @Override
        public Result onKeyPressed(char character, int keyCode) {
            if (Interactable.isKeyComboCtrlC(keyCode) || Interactable.isKeyComboCtrlX(keyCode)) return Result.SUCCESS;
            return super.onKeyPressed(character, keyCode);
        }

        void reset() {
            handler.clear();
            getStringValue().setStringValue("");
            hintText(tr("optional"));
        }
    }
}
