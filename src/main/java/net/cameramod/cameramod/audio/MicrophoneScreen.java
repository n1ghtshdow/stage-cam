package net.cameramod.cameramod.audio;

import net.cameramod.cameramod.CameraModClient;
import net.cameramod.cameramod.ObsConnection;
import net.cameramod.cameramod.StageCamSettings;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

public final class MicrophoneScreen extends Screen {
    private enum Page { MICROPHONES, MIX, OBS }
    private final Screen parent;
    private Page page = Page.MICROPHONES;
    private UUID selected;
    private int panel, column;
    private String notice = "";
    private String obsScene, obsInput, gameInput;
    private boolean obsAuto, obsMute;
    private int obsVolume;
    private List<String> scenes = List.of(), media = List.of(), game = List.of();

    public MicrophoneScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
        var settings = StageCamSettings.get();
        obsScene = settings.obsAudioScene;
        obsInput = settings.obsAudioInput;
        gameInput = settings.obsGameAudio;
        obsAuto = settings.obsAudioAutomatic;
        obsMute = settings.obsAudioMuted;
        obsVolume = settings.obsAudioVolume;
    }

    @Override
    protected void init() {
        panel = Math.min(width - 12, 420);
        column = (panel - 6) / 2;
        int tabWidth = (panel - 6) / 3;
        for (var tab : Page.values()) {
            var button = Button.builder(text(id(tab)), ignored -> {
                page = tab;
                notice = "";
                rebuild();
            }).bounds(left() + tab.ordinal() * (tabWidth + 3), 21, tabWidth, 20).build();
            button.active = page != tab;
            addRenderableWidget(button);
        }
        var data = StageCamMicrophone.library(minecraft);
        var profiles = data == null ? List.<MicrophoneLibrary.Profile>of() : data.profiles();
        var profile = data == null ? null : data.get(selected);
        if (profile == null && data != null) profile = data.selected();
        if (profile == null && !profiles.isEmpty()) profile = profiles.getFirst();
        selected = profile == null ? null : profile.id;
        switch (page) {
            case MICROPHONES -> microphones(data, profiles, profile);
            case MIX -> mix(profile);
            case OBS -> obs();
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, ignored -> onClose())
            .bounds(left(), height - 24, panel, 20).build());
    }

    private void microphones(MicrophoneLibrary data, List<MicrophoneLibrary.Profile> profiles, MicrophoneLibrary.Profile profile) {
        if (data == null) {
            notice = "join_world";
            return;
        }
        var name = field("name", 1, 0, profile == null ? "" : profile.name, ignored -> {});
        button("create", 1, 1, () -> {
            String value = name.getValue().trim();
            var created = data.create(minecraft, value.isBlank() ? text("unnamed").getString() : value);
            data.select(created.id);
            selected = created.id;
            rebuild();
        });
        if (profile != null) {
            addRenderableWidget(Button.builder(Component.literal(profile.name), ignored ->
                minecraft.gui.setScreen(new ProfileList(profiles))).bounds(left(), y(0), column, 19).build());
            button("activate", 0, 1, () -> {
                notice = StageCamMicrophone.activate(minecraft, profile.id) ? "active" : "activation_failed";
            });
            button("rename", 2, 0, () -> {
                if (name.getValue().isBlank()) return;
                profile.name = name.getValue().strip();
                data.save();
                rebuild();
            });
            button("delete", 2, 1, () -> minecraft.gui.setScreen(new ConfirmScreen(yes -> {
                if (yes) StageCamMicrophone.delete(profile.id);
                minecraft.gui.setScreen(this);
            }, text("delete"), Component.literal(profile.name))));
            button("move", 3, 0, () -> {
                profile.move(minecraft);
                StageCamMicrophone.edited(minecraft, profile);
                notice = "moved";
            });
            button("off", 3, 1, () -> StageCamMicrophone.deactivate());
            int set = CameraModClient.activeSet, slot = CameraModClient.activeCamSlot;
            boolean bound = profile.id.equals(data.binding(set, slot));
            var bind = button(bound ? "unbind" : "bind", 4, 0, () -> {
                data.bind(set, slot, bound ? null : profile.id);
                rebuild();
            });
            bind.active = slot > 0 && CameraModClient.activeCamPoint != null;
        }
        toggle("auto_camera", 5, 0, data.auto(), data::auto);
        toggle("with_camera", 5, 1, data.stopWithCamera(), data::stopWithCamera);
    }

    private final class ProfileList extends Screen {
        private final List<MicrophoneLibrary.Profile> profiles;
        private int pageIndex;

        private ProfileList(List<MicrophoneLibrary.Profile> profiles) {
            super(text("title"));
            this.profiles = profiles;
        }

        @Override
        protected void init() {
            int listWidth = Math.min(width - 12, 420);
            int left = (width - listWidth) / 2;
            int pageSize = Math.max(1, (height - 51) / 21);
            pageIndex = Math.min(pageIndex, (profiles.size() - 1) / pageSize);
            for (int index = pageIndex * pageSize; index < Math.min(profiles.size(), (pageIndex + 1) * pageSize); index++) {
                var item = profiles.get(index);
                var label = Component.literal(item.name + " · " + item.dimension + " · "
                    + item.id.toString().substring(0, 8));
                addRenderableWidget(Button.builder(label, ignored -> {
                    selected = item.id;
                    onClose();
                }).bounds(left, 23 + 21 * (index % pageSize), listWidth, 19).build());
            }
            var previous = addRenderableWidget(Button.builder(Component.literal("‹"), ignored -> changePage(-1))
                .bounds(left, height - 24, 32, 20).build());
            previous.active = pageIndex > 0;
            var next = addRenderableWidget(Button.builder(Component.literal("›"), ignored -> changePage(1))
                .bounds(left + listWidth - 32, height - 24, 32, 20).build());
            next.active = (pageIndex + 1) * pageSize < profiles.size();
            addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, ignored -> onClose())
                .bounds(left + 36, height - 24, listWidth - 72, 20).build());
        }

        private void changePage(int direction) {
            pageIndex += direction;
            clearWidgets();
            init();
        }

        @Override public void onClose() { minecraft.gui.setScreen(MicrophoneScreen.this); }
        @Override public boolean isPauseScreen() { return false; }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            graphics.centeredText(font, title, width / 2, 7, 0xFFFFFFFF);
        }
    }

    private void mix(MicrophoneLibrary.Profile profile) {
        if (profile == null) {
            notice = "select_profile";
            return;
        }
        choice("mode", 0, 0, profile.mode, List.of(MicrophoneLibrary.Mode.values()),
            value -> text(id(value)), value -> edit(profile, () -> profile.mode = value));
        number("radius", 0, 1, profile.radius, 1, 128, value -> edit(profile, () -> profile.radius = value));
        number("master", 1, 0, profile.master, 0, 200, value -> edit(profile, () -> profile.master = value));
        number("environment", 1, 1, profile.environment, 0, 200, value -> edit(profile, () -> profile.environment = value));
        number("speech", 2, 0, profile.speech, 0, 200, value -> edit(profile, () -> profile.speech = value));
        toggle("mono", 2, 1, profile.mono, value -> edit(profile, () -> profile.mono = value));
        toggle("world", 3, 0, profile.world, value -> edit(profile, () -> profile.world = value));
        toggle("voice", 3, 1, profile.voice, value -> edit(profile, () -> profile.voice = value));
    }

    private void edit(MicrophoneLibrary.Profile profile, Runnable change) {
        change.run();
        StageCamMicrophone.edited(minecraft, profile);
    }

    private void obs() {
        selectable("scene", 0, 0, obsScene, scenes, name -> obsScene = name);
        selectable("media", 0, 1, obsInput, media, name -> obsInput = name);
        selectable("game", 1, 0, gameInput, game, name -> gameInput = name);
        toggle("automatic", 1, 1, obsAuto, value -> obsAuto = value);
        number("volume", 2, 0, obsVolume, 0, 200, value -> obsVolume = value);
        toggle("mute", 2, 1, obsMute, value -> obsMute = value);
        button("setup", 3, 0, () -> {
            if (obsScene.isBlank() || obsAuto && (gameInput.isBlank() || gameInput.equals(obsInput))
                || !StageCamMicrophone.ensureEndpoint()) {
                notice = "setup_invalid";
                return;
            }
            var settings = StageCamSettings.get();
            settings.obsAudioScene = obsScene.trim();
            settings.obsAudioInput = obsInput.isBlank() ? "StageCam Audio" : obsInput.trim();
            settings.obsGameAudio = gameInput.trim();
            settings.obsAudioAutomatic = obsAuto;
            settings.obsAudioMuted = obsMute;
            settings.obsAudioVolume = obsVolume;
            ObsConnection.get().configureAudio(settings, true);
            notice = "setup_sent";
        });
        button("release", 3, 1, () -> {
            ObsConnection.get().configureAudio(StageCamSettings.get(), false);
            notice = "released";
        });
        button("refresh", 4, 0, () -> {
            var obs = ObsConnection.get();
            var s = obs.scenes();
            var m = obs.audioInputs(false);
            var g = obs.audioInputs(true);
            CompletableFuture.allOf(s, m, g).whenComplete((ignored, failure) -> minecraft.execute(() -> {
                if (minecraft.gui.screen() != this) return;
                if (failure == null) {
                    scenes = s.join();
                    media = m.join();
                    game = g.join();
                    rebuild();
                } else notice = "obs_disconnected";
            }));
        });
    }

    private void selectable(String key, int row, int col, String current, List<String> options, Consumer<String> changed) {
        if (options.isEmpty()) field(key, row, col, current, changed);
        else {
            var values = new ArrayList<>(options);
            if (!values.contains(current)) values.addFirst(current);
            if (key.equals("media") && !values.contains("StageCam Audio")) values.addFirst("StageCam Audio");
            if (key.equals("game") && !values.contains("")) values.addFirst("");
            choice(key, row, col, current, values,
                value -> value.isEmpty() ? Component.translatable("screen.cameramod.none") : Component.literal(value), changed);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, width / 2, 7, 0xFFFFFFFF);
        Component status = text(StageCamMicrophone.receiving() ? StageCamMicrophone.live() ? "live" : "silent" : "waiting");
        if (page == Page.OBS) status = status.copy().append(" · OBS ").append(Component.translatable(
            "screen.cameramod.status." + id(ObsConnection.get().audioStatus())));
        graphics.text(font, status, left(), height - 36, 0xFFE0E0E0);
        if (!notice.isEmpty()) graphics.text(font, text(notice), left(), height - 48, 0xFFFFCE82);
    }

    private void rebuild() { clearWidgets(); init(); }

    private Button button(String key, int row, int col, Runnable action) {
        return addRenderableWidget(Button.builder(text(key), ignored -> action.run()).bounds(x(col), y(row), column, 19).build());
    }

    private void toggle(String key, int row, int col, boolean value, Consumer<Boolean> changed) {
        addRenderableWidget(CycleButton.onOffBuilder(value).create(x(col), y(row), column, 19, text(key),
            (button, selected) -> changed.accept(selected)));
    }

    private <T> void choice(String key, int row, int col, T value, List<T> values, Function<T, Component> label, Consumer<T> changed) {
        addRenderableWidget(CycleButton.builder(label, value).withValues(values)
            .create(x(col), y(row), column, 19, text(key), (button, selection) -> changed.accept(selection)));
    }

    private EditBox field(String key, int row, int col, String value, Consumer<String> changed) {
        int labelWidth = Math.min(font.width(text(key)) + 4, column / 2);
        addRenderableWidget(new StringWidget(x(col), y(row), labelWidth, 19, text(key), font).setMaxWidth(labelWidth - 2));
        var box = new EditBox(font, x(col) + labelWidth, y(row), column - labelWidth, 19, text(key));
        box.setMaxLength(128);
        box.setValue(value);
        box.setResponder(changed);
        return addRenderableWidget(box);
    }

    private void number(String key, int row, int col, int value, int min, int max, Consumer<Integer> changed) {
        var box = field(key, row, col, Integer.toString(value), ignored -> {});
        box.setMaxLength(3);
        box.setResponder(input -> {
            int number;
            try { number = Integer.parseInt(input); }
            catch (NumberFormatException exception) { number = -1; }
            boolean valid = number >= min && number <= max;
            box.setTextColor(valid ? 0xFFE0E0E0 : 0xFFFF7777);
            if (valid) changed.accept(number);
        });
    }

    private int left() { return (width - panel) / 2; }
    private int x(int columnIndex) { return left() + columnIndex * (column + 6); }
    private static int y(int row) { return 44 + row * 21; }
    private static String id(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }
    private static Component text(String key) { return Component.translatable("screen.cameramod.studio." + key); }
}
