package com.genesiz.hexacreatecore.threedified.ambiance;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;


public final class NaturalGroundClassifier {

  private static final TagKey<Block> TAG_C_GRAVELS =
  TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "gravels"));
  private static final TagKey<Block> TAG_C_SANDS =
  TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "sands"));
  private static final TagKey<Block> TAG_C_DIRTS =
  TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "dirts"));

  private NaturalGroundClassifier() {}

  private static final TagKey<Block> TAG_C_STONES =
  TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "stones"));
  private static final TagKey<Block> TAG_C_SANDSTONES =
  TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "sandstones"));

  public static boolean isNaturalTerrainSurface(ClientLevel level, BlockPos pos, BlockState state) {
    if (state.isAir() || !state.getFluidState().isEmpty()) return false;
    if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(BlockTags.PLANKS)
    || state.is(BlockTags.WOODEN_SLABS) || state.is(BlockTags.WOODEN_STAIRS)
    || state.is(BlockTags.STONE_BRICKS) || state.is(BlockTags.WALLS) || state.is(BlockTags.FENCES)) {
      return false;
    }

    if (state.is(BlockTags.DIRT)
    || state.is(BlockTags.SAND)
    || state.is(BlockTags.SNOW)
    || state.is(BlockTags.ICE)
    || state.is(BlockTags.NYLIUM)
    || state.is(BlockTags.MOSS_REPLACEABLE)
    || state.is(BlockTags.BASE_STONE_OVERWORLD)
    || state.is(BlockTags.BASE_STONE_NETHER)
    || state.is(BlockTags.TERRACOTTA)
    || state.is(TAG_C_GRAVELS)
    || state.is(TAG_C_SANDS)
    || state.is(TAG_C_DIRTS)
    || state.is(TAG_C_STONES)
    || state.is(TAG_C_SANDSTONES)) {
      return state.isFaceSturdy(level, pos, Direction.UP) || state.is(BlockTags.SNOW);
    }

    if (!state.isFaceSturdy(level, pos, Direction.UP)) return false;

    SoundType sound = state.getSoundType(level, pos, null);
    return sound == SoundType.GRASS
    || sound == SoundType.WET_GRASS
    || sound == SoundType.SAND
    || sound == SoundType.SUSPICIOUS_SAND
    || sound == SoundType.GRAVEL
    || sound == SoundType.SUSPICIOUS_GRAVEL
    || sound == SoundType.SNOW
    || sound == SoundType.MOSS
    || sound == SoundType.SOUL_SAND
    || sound == SoundType.SOUL_SOIL
    || sound == SoundType.MUD
    || sound == SoundType.ROOTED_DIRT
    || sound == SoundType.NYLIUM
    || sound == SoundType.TUFF
    || sound == SoundType.DEEPSLATE
    || sound == SoundType.BASALT
    || sound == SoundType.CALCITE
    || sound == SoundType.DRIPSTONE_BLOCK
    || sound == SoundType.NETHERRACK;
  }

  /**
   * Scans downward from WORLD_SURFACE through tree canopies (leaves, logs, vines) to locate
   * the true natural terrain surface block underneath. Stops if it hits water, lava, or a
   * non-natural man-made roof/floor.
   */
  public static int findNaturalSurfaceY(ClientLevel level, int wx, int wz, int maxCanopyDrop, BlockPos.MutableBlockPos cursor) {
    int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
    int minScanY = Math.max(level.getMinBuildHeight() + 1, topY - maxCanopyDrop);

    for (int wy = topY - 1; wy >= minScanY; wy--) {
      cursor.set(wx, wy, wz);
      BlockState state = level.getBlockState(cursor);
      if (state.isAir()) continue;
      if (!state.getFluidState().isEmpty()) return Integer.MIN_VALUE;

      // Pass right through tree canopies and hanging vegetation
      if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || !state.canOcclude()) {
        continue;
      }

      // Hit an opaque solid block: accept only if it's a valid natural biome surface
      if (isNaturalTerrainSurface(level, cursor, state)) {
        return wy;
      }
      return Integer.MIN_VALUE;
    }
    return Integer.MIN_VALUE;
  }


  public static boolean isNaturalGround(ClientLevel level, BlockPos pos, BlockState state, Player player) {
    if (state.isAir() || !state.getFluidState().isEmpty()) return false;

    boolean validTop = state.isFaceSturdy(level, pos, Direction.UP)
      || state.is(BlockTags.SNOW)
      || state.is(BlockTags.LEAVES)
      || state.is(BlockTags.WOOL_CARPETS)
      || state.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock;
    if (!validTop) return false;

    if (state.is(BlockTags.DIRT)
        || state.is(BlockTags.SAND)
        || state.is(BlockTags.SNOW)
        || state.is(BlockTags.ICE)
        || state.is(BlockTags.LEAVES)
        || state.is(BlockTags.WOOL)
        || state.is(BlockTags.WOOL_CARPETS)
        || state.is(BlockTags.SOUL_SPEED_BLOCKS)
        || state.is(BlockTags.NYLIUM)
        || state.is(BlockTags.MOSS_REPLACEABLE)
        || state.is(TAG_C_GRAVELS)
        || state.is(TAG_C_SANDS)
        || state.is(TAG_C_DIRTS)
        || state.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock) {
      return true;
    }

    SoundType sound = state.getSoundType(level, pos, player);
    return sound == SoundType.GRASS
      || sound == SoundType.WET_GRASS
      || sound == SoundType.SAND
      || sound == SoundType.SUSPICIOUS_SAND
      || sound == SoundType.GRAVEL
      || sound == SoundType.SUSPICIOUS_GRAVEL
      || sound == SoundType.SNOW
      || sound == SoundType.WOOL
      || sound == SoundType.MOSS
      || sound == SoundType.MOSS_CARPET
      || sound == SoundType.SOUL_SAND
      || sound == SoundType.SOUL_SOIL
      || sound == SoundType.MUD
      || sound == SoundType.MUDDY_MANGROVE_ROOTS
      || sound == SoundType.ROOTED_DIRT
      || sound == SoundType.NYLIUM
      || sound == SoundType.AZALEA_LEAVES
      || sound == SoundType.CHERRY_LEAVES;
  }

  /**
   * Computes an RGB footprint color automatically adapted to the ground block beneath the foot
   * (biome grass/foliage tint, snow/ice scuff, or darkened map color for sand/mud/modded blocks).
   */
  public static int sampleFootprintRgb(ClientLevel level, BlockPos pos, BlockState state) {
    if (state.is(BlockTags.ICE)) {
      // Frosted white-cyan boot scuff on ice
      return 0xD8F2FF;
    }

    Minecraft mc = Minecraft.getInstance();
    int tint = (mc != null && mc.getBlockColors() != null)
      ? mc.getBlockColors().getColor(state, level, pos, 0)
      : -1;

    int baseRgb;
    if (tint != -1) {
      baseRgb = tint & 0x00FFFFFF;
    } else {
      int mapCol = state.getMapColor(level, pos).col;
      baseRgb = (mapCol != 0) ? (mapCol & 0x00FFFFFF) : 0x6E5D4B;
    }

    // Darken the surface color to look like compressed/indented ground (slightly deeper on snow/sand)
    float shade = (state.is(BlockTags.SNOW) || state.is(BlockTags.SAND)) ? 0.68f : 0.56f;
    int r = Mth.clamp(Math.round(((baseRgb >> 16) & 0xFF) * shade), 0, 255);
    int g = Mth.clamp(Math.round(((baseRgb >> 8) & 0xFF) * shade), 0, 255);
    int b = Mth.clamp(Math.round((baseRgb & 0xFF) * shade), 0, 255);
    return (r << 16) | (g << 8) | b;
  }
}

