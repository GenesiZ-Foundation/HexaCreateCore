package com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds;

import com.genesiz.hexacreatecore.threedified.ambiance.critters.CritterPool;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public interface CritterKind {

  void trySpawn(
    ClientLevel level, Vec3 eyePos, RandomSource rng,
    CritterPool pool, int cap, Holder<Biome> biomeHolder,
    boolean isDuskOrNight, boolean isRaining, float temp
  );

  void tick(
    CritterPool pool, int slot, ClientLevel level, Vec3 eyePos,
    RandomSource rng, float simTicks,
    boolean hasWake, float wakeX, float wakeY, float wakeZ, float wakeSpeed
  );

  void render(
    CritterPool pool, int slot, VertexConsumer consumer, Matrix4f poseMat,
    Vector3f camRight, Vector3f camUp,
    float rx, float ry, float rz, float animAge, float envFade
  );
}
