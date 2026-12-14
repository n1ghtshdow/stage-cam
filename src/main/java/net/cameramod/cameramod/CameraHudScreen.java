package net.cameramod.cameramod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

final class CameraHudScreen extends Screen {
    CameraHudScreen() {
        super(Component.translatable("screen.cameramod.hud"));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        graphics.centeredText(font, title, width / 2, (height - 118) / 2 - 18, 0xFFFFFFFF);
    }

    @Override
    protected void init() {
        int x = (width - 200) / 2;
        int y = (height - 118) / 2;
        for (var layer : CameraHudSettings.Layer.values()) {
            addRenderableWidget(CycleButton.onOffBuilder(CameraHudSettings.isEnabled(layer))
                .create(x, y, 200, 20, Component.translatable("option.cameramod.hud." + layer.key),
                    (button, enabled) -> CameraHudSettings.setEnabled(layer, enabled)));
            y += 24;
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
            .bounds(x, y + 2, 200, 20).build());
    }
}
