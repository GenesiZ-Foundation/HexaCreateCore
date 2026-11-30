package com.genesiz.hexacreatecore.threedified.ambiance.critters;

import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.AnnoyingBug;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.AntCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.ButterflyCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.CaveGlowGnatCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.CritterKind;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.DandelionFluffCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.DragonflyCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.FireflyCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.FishSchoolCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.FishShadowCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.MothCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.SandCrabCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.ScarabCritter;
import com.genesiz.hexacreatecore.threedified.ambiance.critters.kinds.UnderwaterPlanktonCritter;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class CritterSpawner {

  private static final List<CritterKind> KINDS = List.of(
    FireflyCritter.INSTANCE,
    AntCritter.INSTANCE,
    ButterflyCritter.INSTANCE,
    DragonflyCritter.INSTANCE,
    MothCritter.INSTANCE,
    SandCrabCritter.INSTANCE,
    ScarabCritter.INSTANCE,
    CaveGlowGnatCritter.INSTANCE,
    AnnoyingBug.INSTANCE,
    DandelionFluffCritter.INSTANCE,
    UnderwaterPlanktonCritter.INSTANCE,
    FishShadowCritter.INSTANCE,
    FishSchoolCritter.INSTANCE
  );

  private CritterSpawner() {}

  public static void trySpawnAmbientCritters(
    ClientLevel level,
    Vec3 eyePos,
    RandomSource rng,
    CritterPool pool,
    int critterCap
  ) {
    if (level.dimension() != Level.OVERWORLD || critterCap <= 0) return;

    BlockPos centerPos = BlockPos.containing(eyePos);
    Holder<Biome> biomeHolder = level.getBiome(centerPos);

    float dayTime = level.getTimeOfDay(1.0f);
    boolean isDuskOrNight = dayTime >= 0.23f && dayTime <= 0.77f;
    boolean isRaining = level.isRaining();
    float temp = biomeHolder.value().getBaseTemperature();

    CritterKind chosen = KINDS.get(rng.nextInt(KINDS.size()));
    chosen.trySpawn(level, eyePos, rng, pool, critterCap, biomeHolder, isDuskOrNight, isRaining, temp);
  }
}
