package net.cameramod.cameramod;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class CameraCompatibilityPlugin implements IMixinConfigPlugin {
    @Override
    public List<String> getMixins() {
        var loader = FabricLoader.getInstance();
        var mixins = new ArrayList<String>();
        if (loader.isModLoaded("cameraoverhaul")) {
            mixins.add("CameraOverhaulSystemMixin");
            mixins.add("CameraOverhaulTimeMixin");
        }
        if (loader.isModLoaded("ambient_camera")) mixins.add("AmbientCameraMixin");
        return mixins;
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return true; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo info) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo info) {}
}
