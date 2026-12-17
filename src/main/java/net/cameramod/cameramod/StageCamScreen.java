package net.cameramod.cameramod;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

public final class StageCamScreen extends Screen {
    private enum Page { GENERAL, RENDERING, WINDOW, OBS, STUDIO }

    private final Screen parent;
    private Page page = Page.GENERAL;
    private String notice = "";
    private List<String> scenes = List.of();
    private List<String> sources = List.of();
    private int panel;
    private int column;

    public StageCamScreen(Screen parent) {
        super(label("title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        panel = Math.min(width - 12, 410);
        column = (panel - 6) / 2;
        int tabWidth = (panel - 3 * (Page.values().length - 1)) / Page.values().length;
        for (var tab : Page.values()) {
            var button = Button.builder(label("page." + id(tab)), ignored -> {
                if (tab == Page.STUDIO) {
                    apply();
                    minecraft.gui.setScreen(new net.cameramod.cameramod.audio.MicrophoneScreen(this));
                    return;
                }
                page = tab;
                notice = "";
                rebuild();
            }).bounds(left() + tab.ordinal() * (tabWidth + 3), 23, tabWidth, 20).build();
            button.active = tab != page;
            addRenderableWidget(button);
        }

        var settings = StageCamSettings.get();
        switch (page) {
            case GENERAL -> general(settings);
            case RENDERING -> rendering(settings);
            case WINDOW -> window(settings);
            case OBS -> obs(settings);
        }
        int footer = height - 24;
        addRenderableWidget(Button.builder(label("reset"), ignored -> {
            StageCamSettings.reset();
            CameraHudSettings.reset();
            apply();
            rebuild();
        }).bounds(left(), footer, column, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, ignored -> onClose())
            .bounds(left() + column + 6, footer, column, 20).build());
    }

    private void general(StageCamSettings settings) {
        toggle("indicator", 0, 0, settings.indicator, value -> settings.indicator = value);
        toggle("markers", 0, 1, settings.markers, value -> settings.markers = value);
        toggle("dynamic_title", 1, 0, settings.dynamicTitle, value -> {
            settings.dynamicTitle = value;
            CameraModClient.applyWindowSettings();
        });
        for (var layer : CameraHudSettings.Layer.values()) {
            toggle(layer == CameraHudSettings.Layer.TITLE ? "title_layer" : layer.key, 2 + layer.ordinal() / 2, layer.ordinal() % 2, CameraHudSettings.isEnabled(layer),
                enabled -> CameraHudSettings.setEnabled(layer, enabled));
        }
    }

    private void rendering(StageCamSettings settings) {
        choice("fps", 0, 0, settings.fps, List.of(StageCamSettings.FRAME_RATES),
            value -> value == 0 ? label("unlimited") : Component.literal(value + " FPS"), value -> settings.fps = value);
        choice("resolution", 0, 1, settings.resolution, List.of(StageCamSettings.Resolution.values()),
            value -> value.width == 0 ? label("custom") : Component.literal(value.width + "×" + value.height),
            value -> { settings.resolution = value; rebuild(); });
        if (settings.resolution == StageCamSettings.Resolution.CUSTOM) {
            number("width", 1, 0, settings.customWidth, 160, 4096, value -> settings.customWidth = value);
            number("height", 1, 1, settings.customHeight, 90, 2160, value -> settings.customHeight = value);
        }
        number("entities", 2, 0, settings.entityDistance, 0, 512, value -> settings.entityDistance = value);
        toggle("particles", 2, 1, settings.particles, value -> settings.particles = value);
        toggle("clouds", 3, 0, settings.clouds, value -> settings.clouds = value);
        toggle("shadows", 3, 1, settings.entityShadows, value -> settings.entityShadows = value);
    }

    private void window(StageCamSettings settings) {
        choice("window_mode", 0, 0, settings.windowMode, List.of(StageCamSettings.WindowMode.values()),
            value -> label(id(value)), value -> {
                settings.windowMode = value;
                CameraModClient.applyWindowSettings();
            });
        choice("scaling", 0, 1, settings.scaling, List.of(StageCamSettings.Scaling.values()),
            value -> label(id(value)), value -> settings.scaling = value);
        toggle("floating", 1, 0, settings.floating, value -> {
            settings.floating = value;
            CameraModClient.applyWindowSettings();
        });
        toggle("remember", 1, 1, settings.rememberWindow, value -> settings.rememberWindow = value);
    }

    private void obs(StageCamSettings settings) {
        toggle("obs_enabled", 0, 0, settings.obsEnabled, enabled -> settings.obsEnabled = enabled);
        toggle("reconnect", 0, 1, settings.obsReconnect, enabled -> settings.obsReconnect = enabled);
        field("host", 1, 0, settings.obsHost, false, value -> settings.obsHost = value);
        number("port", 1, 1, settings.obsPort, 1, 65535, value -> settings.obsPort = value);
        field("password", 2, 0, settings.obsPassword, true, value -> settings.obsPassword = value);
        choice("obs_mode", 2, 1, settings.obsMode, List.of(StageCamSettings.ObsMode.values()),
            value -> label(id(value)), value -> { settings.obsMode = value; rebuild(); });
        selection("obs_scene", 3, 0, settings.obsScene, scenes, value -> {
            settings.obsScene = value;
            sources = List.of();
        });
        if (settings.obsMode == StageCamSettings.ObsMode.VISIBILITY) {
            selection("source", 3, 1, settings.obsSource, sources, value -> settings.obsSource = value);
            button("show", 5, 0, () -> manual(true));
            button("hide", 5, 1, () -> manual(false));
        } else {
            selection("gameplay", 3, 1, settings.obsGameplayScene, scenes, value -> settings.obsGameplayScene = value);
            toggle("previous", 5, 0, settings.obsReturnPrevious, value -> settings.obsReturnPrevious = value);
        }
        button("connect", 4, 0, () -> {
            apply();
            notice = "applied";
        });
        button("test", 4, 1, () -> {
            notice = "working";
            ObsConnection.get().test(settings).whenComplete((result, error) -> onClient(() ->
                notice = error == null ? "test_ok"
                    : "authentication".equals(error.getMessage()) ? "test_auth" : "test_failed"));
        });
        button("refresh", 6, 0, () -> refresh(false));
        if (settings.obsMode == StageCamSettings.ObsMode.VISIBILITY) button("refresh_sources", 6, 1, () -> refresh(true));
    }

    private void selection(String key, int row, int col, String value, List<String> available, Consumer<String> change) {
        if (available.isEmpty() || (!value.isEmpty() && !available.contains(value))) {
            field(key, row, col, value, false, change);
            return;
        }
        var choices = new java.util.ArrayList<>(available);
        choices.addFirst("");
        choice(key, row, col, value, choices, item -> item.isEmpty() ? label("none") : Component.literal(item), change);
    }

    private void refresh(boolean items) {
        notice = "working";
        var obs = ObsConnection.get();
        var scene = StageCamSettings.get().obsScene;
        var result = items ? obs.sources(scene) : obs.scenes();
        result.whenComplete((names, error) -> onClient(() -> {
            if (error == null) {
                if (items && scene.equals(StageCamSettings.get().obsScene)) sources = names;
                if (!items) scenes = names;
                notice = names.isEmpty() ? "empty" : "loaded";
                rebuild();
            } else {
                notice = "request_failed";
            }
        }));
    }

    private void manual(boolean enabled) {
        var settings = StageCamSettings.get();
        ObsConnection.get().manualVisibility(settings.obsScene, settings.obsSource, enabled)
            .whenComplete((result, error) -> onClient(() -> notice = error == null ? "manual_ok" : "request_failed"));
    }

    private void onClient(Runnable update) {
        Minecraft.getInstance().execute(() -> {
            if (Minecraft.getInstance().gui.screen() == this) update.run();
        });
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    private void apply() {
        var settings = StageCamSettings.get();
        settings.validate();
        StageCamSettings.save();
        CameraModClient.applyWindowSettings();
        ObsConnection.get().configure(settings);
    }

    @Override
    public void onClose() {
        apply();
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.centeredText(font, title, width / 2, 9, 0xFFFFFFFF);
        if (page == Page.OBS) {
            Component status = label("status." + id(ObsConnection.get().status()));
            graphics.text(font, status, left(), Math.min(row(7) + 3, height - 37), 0xFFE0E0E0);
            if (!notice.isEmpty()) graphics.text(font, label("notice." + notice),
                left() + column + 6, Math.min(row(7) + 3, height - 37), 0xFFE0E0E0);
        }
    }

    private void toggle(String key, int row, int col, boolean value, Consumer<Boolean> change) {
        addRenderableWidget(CycleButton.onOffBuilder(value).withTooltip(ignored -> tip(key))
            .create(x(col), row(row), column, 20, label(key), (button, selected) -> change.accept(selected)));
    }

    private <T> void choice(String key, int row, int col, T value, Collection<T> values,
                            Function<T, Component> text, Consumer<T> change) {
        addRenderableWidget(CycleButton.builder(text, value).withValues(values).withTooltip(ignored -> tip(key))
            .create(x(col), row(row), column, 20, label(key), (button, selected) -> change.accept(selected)));
    }

    private void button(String key, int row, int col, Runnable action) {
        addRenderableWidget(Button.builder(label(key), ignored -> action.run())
            .bounds(x(col), row(row), column, 20).build()).setTooltip(tip(key));
    }

    private void number(String key, int row, int col, int value, int min, int max, Consumer<Integer> change) {
        var box = field(key, row, col, Integer.toString(value), false, ignored -> {});
        box.setMaxLength(5);
        box.setResponder(input -> {
            int number;
            try {
                number = Integer.parseInt(input);
            } catch (NumberFormatException ignored) {
                number = min - 1;
            }
            boolean valid = number >= min && number <= max;
            box.setTextColor(valid ? 0xFFE0E0E0 : 0xFFFF7777);
            if (valid) change.accept(number);
        });
    }

    private EditBox field(String key, int row, int col, String value, boolean secret, Consumer<String> change) {
        int x = x(col);
        int y = row(row);
        int labelWidth = Math.min(font.width(label(key)) + 4, column / 2);
        addRenderableWidget(new net.minecraft.client.gui.components.StringWidget(x, y, labelWidth, 20, label(key), font).setMaxWidth(labelWidth - 3));
        var box = new EditBox(font, x + labelWidth, y, column - labelWidth, 20, label(key)) {
            @Override
            public void updateWidgetNarration(NarrationElementOutput output) {
                if (secret) output.add(NarratedElementType.TITLE, label(key));
                else super.updateWidgetNarration(output);
            }
        };
        if (secret) box.addFormatter((text, start) ->
            FormattedCharSequence.forward("•".repeat(text.length()), Style.EMPTY));
        box.setMaxLength(256);
        box.setValue(value);
        box.setResponder(change);
        box.setTooltip(tip(key));
        addRenderableWidget(box);
        return box;
    }

    private int left() { return (width - panel) / 2; }
    private int x(int col) { return left() + col * (column + 6); }
    private static int row(int row) { return 47 + row * 22; }

    private static Component label(String key) { return Component.translatable("screen.cameramod." + key); }
    private static Tooltip tip(String key) { return Tooltip.create(label("tip." + key)); }
    private static String id(Enum<?> value) { return value.name().toLowerCase(java.util.Locale.ROOT); }
}
