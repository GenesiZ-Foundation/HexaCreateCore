package com.genesiz.hexacreatecore.threedified.ambiance;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;

public enum AmbiancePreset {
  /** Temperate Overworld pollen & dust motes. */
  OVERWORLD_MOTES(
    0xFFE8F5A8, 0xFF9DF0C8,
    0.020f, 0.035f,
    0.22f,
    110, 150,
    (byte) 0
  ),
  /** Hot-biome ground-level dust motes. */
  HOT_GROUND_DUST(
    0xFFDCC28E, 0xFFC8A972,
    0.022f, 0.038f,
    0.26f,
    95, 135,
    (byte) 0
  ),
  /** Desert flying sand grains & extra wind-swept dust. */
  DESERT_SAND(
    0xFFE8CA8C, 0xFFD2AA68,
    0.022f, 0.042f,
    0.34f,
    80, 120,
    (byte) 0
  ),
  /** Forest wind-swept 3D tumbling leaves with random flutter. */
  FOREST_LEAVES(
    0xFF78B84A, 0xFFD99838,
    0.068f, 0.118f,
    0.18f,
    105, 155,
    (byte) 1
  ),
  /** Lush tropical 3D tumbling leaves in jungle biomes. */
  JUNGLE_LEAVES(
    0xFF3FA848, 0xFF68C454,
    0.072f, 0.124f,
    0.16f,
    110, 160,
    (byte) 1
  ),
  /** Sparse rainforest raindrops dripping down from jungle tree leaves. */
  JUNGLE_CANOPY_RAIN(
    0xFFA8DFFF, 0xFF7EC8F5,
    0.018f, 0.028f,
    0.08f,
    35, 65,
    (byte) 3
  ),
  /** Light, gentle snowflakes falling in cold biomes instead of pollen. */
  COLD_SNOW(
    0xFFF4FAFF, 0xFFDCEEFF,
    0.024f, 0.042f,
    0.14f,
    130, 185,
    (byte) 4
  ),
  /** Dim floating mineral spores & dust below Y=54 or inside enclosed caves. */
  CAVE_SPORES(
    0xFF76B4D8, 0xFF9E8CE8,
    0.019f, 0.032f,
    0.18f,
    120, 170,
    (byte) 0
  ),
  /** Violent Venus-like super-rotating embers & ash in the Nether. */
  NETHER_EMBERS(
    0xFFFF6E24, 0xFFFFC84A,
    0.024f, 0.045f,
    0.34f,
    75, 115,
    (byte) 0
  ),
  /** Dense, aggressive violet/cyan Void atmosphere swirling in The End. */
  END_VOID_MOTES(
    0xFFD47BFF, 0xFF6CE6FF,
    0.024f, 0.045f,
    0.36f,
    95, 140,
    (byte) 0
  ),
  /** High-speed shooting-star meteors streaking across the End sky and void abyss. */
  END_ATOMIZATION_RAY(
    0xFFFFD8FF, 0xFF8CE8FF,
    0.075f, 0.135f,
    0.14f,
    70, 130,
    (byte) 2
  );

  public static final byte KIND_CUBE     = 0;
  public static final byte KIND_LEAF     = 1;
  public static final byte KIND_METEOR   = 2;
  public static final byte KIND_RAINDROP = 3;
  public static final byte KIND_SNOW     = 4;

  public final int primaryColor;
  public final int secondaryColor;
  public final float minSize;
  public final float maxSize;
  public final float fluidCoupling;
  public final int minLifeTicks;
  public final int maxLifeTicks;
  public final byte renderKind;

  AmbiancePreset(
    int primaryColor, int secondaryColor,
    float minSize, float maxSize,
    float fluidCoupling,
    int minLifeTicks, int maxLifeTicks,
    byte renderKind
  ) {
    this.primaryColor = primaryColor;
    this.secondaryColor = secondaryColor;
    this.minSize = minSize;
    this.maxSize = maxSize;
    this.fluidCoupling = fluidCoupling;
    this.minLifeTicks = minLifeTicks;
    this.maxLifeTicks = maxLifeTicks;
    this.renderKind = renderKind;
  }

  public boolean isMeteor() {
    return renderKind == KIND_METEOR;
  }

  public boolean isLeaf() {
    return renderKind == KIND_LEAF;
  }

  public boolean isCanopyRain() {
    return renderKind == KIND_RAINDROP;
  }

  public static AmbiancePreset resolve(Level level, BlockPos playerPos, RandomSource rng) {
    var dim = level.dimension();
    if (dim == Level.END) {
      return (rng.nextFloat() < 0.075f) ? END_ATOMIZATION_RAY : END_VOID_MOTES;
    }
    if (dim == Level.NETHER) {
      return NETHER_EMBERS;
    }

    boolean canSeeSky = level.canSeeSky(playerPos);
    if (!canSeeSky && playerPos.getY() < 54) {
      return CAVE_SPORES;
    }

    Holder<Biome> biomeHolder = level.getBiome(playerPos);
    Biome biome = biomeHolder.value();
    float temp = biome.getBaseTemperature();

    // 1. Jungle biomes: abundant leaves + sparse rainforest canopy raindrops
    if (biomeHolder.is(BiomeTags.IS_JUNGLE)) {
      float roll = rng.nextFloat();
      if (roll < 0.28f) return JUNGLE_CANOPY_RAIN;
      if (roll < 0.82f) return JUNGLE_LEAVES;
      return OVERWORLD_MOTES;
    }

    // 2. Cold biomes: light falling snow instead of pollen
    if (temp < 0.25f || biome.coldEnoughToSnow(playerPos)) {
      return COLD_SNOW;
    }

    // 3. Desert & hot biomes: flying sand and extra ground dust
    boolean isDesert = biomeHolder.is(BiomeTags.IS_BADLANDS) || (temp >= 1.8f && !biome.hasPrecipitation());
    if (isDesert) {
      return DESERT_SAND;
    }
    if (temp >= 1.0f) {
      return HOT_GROUND_DUST;
    }

    // 4. Forest & taiga biomes: leaves flying randomly around with the fluid field
    if (biomeHolder.is(BiomeTags.IS_FOREST) || biomeHolder.is(BiomeTags.IS_TAIGA)) {
      return (rng.nextFloat() < 0.72f) ? FOREST_LEAVES : OVERWORLD_MOTES;
    }

    // Fallback leaf check when standing near isolated trees in plains/meadows
    if (canSeeSky && rng.nextFloat() < 0.35f) {
      int ox = rng.nextInt(15) - 7;
      int oz = rng.nextInt(15) - 7;
      for (int dy = 2; dy <= 10; dy += 2) {
        BlockState state = level.getBlockState(playerPos.offset(ox, dy, oz));
        if (state.is(BlockTags.LEAVES)) {
          return FOREST_LEAVES;
        }
      }
    }

    return OVERWORLD_MOTES;
  }
}

