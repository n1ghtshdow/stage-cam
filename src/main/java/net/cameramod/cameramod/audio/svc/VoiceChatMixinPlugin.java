package net.cameramod.cameramod.audio.svc;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class VoiceChatMixinPlugin implements IMixinConfigPlugin {
    public static boolean supported() {
        return FabricLoader.getInstance().getModContainer("voicechat")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString().equals("2.6.28+26.2"))
            .orElse(false);
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return supported();
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo info) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo info) {}
}
