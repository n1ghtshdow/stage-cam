package net.cameramod.cameramod.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface LevelOutlineAccessor {
    @Accessor("entityOutlineTarget")
    RenderTarget stagecam$getOutline();

    @Mutable
    @Accessor("entityOutlineTarget")
    void stagecam$setOutline(RenderTarget target);
}
