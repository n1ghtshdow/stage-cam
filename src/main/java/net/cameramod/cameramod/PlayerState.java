package net.cameramod.cameramod;

import net.minecraft.world.level.GameType;

public record PlayerState(double x, double y, double z, float yaw, float pitch, GameType gameMode) {}
