package com.genesiz.hexacreatecore.threedified.threedishapes_hooks;

import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceFluidField;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbiancePlayerWake;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public final class PlantSwayHook {

  private static final TagKey<Block> TAG_C_MUSHROOMS =
  TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "mushrooms"));
  private static final TagKey<Block> TAG_MC_MUSHROOMS =
  TagKey.create(Registries.BLOCK, ResourceLocation.withDefaultNamespace("mushrooms"));
  private static final int WIND_SUBCELLS = 16;
  private static final float[] CHUNK_WIND_X = new float[WIND_SUBCELLS];
  private static final float[] CHUNK_WIND_Z = new float[WIND_SUBCELLS];

  private static final Vector3f FLUID_SAMPLE = new Vector3f();
  private static final PlantMesh[] EMPTY_PLANTS =
(PlantMesh[]) java.lang.reflect.Array.newInstance(PlantMesh.class, 0);
  private static final LongOpenHashSet PENDING_DIRTY_SECTIONS = new LongOpenHashSet();
  private static final Long2IntOpenHashMap DELAYED_DIRTY_SECTIONS = new Long2IntOpenHashMap(64);

  private static final Map<Long, CachedPlantChunk> CHUNK_CACHE = new HashMap<>(128);
  private static volatile LongSet suppressedPlantBlocks = LongSets.EMPTY_SET;
  private static LongSet dirtySections = new LongOpenHashSet();

  private static ClientLevel cachedLevel = null;
  private static double lastEvalX = Double.NaN;
  private static double lastEvalY = Double.NaN;
  private static double lastEvalZ = Double.NaN;

  private static float lastPlantRadius = -1.0f;
  private static int lastMaxPlants = -1;

  private PlantSwayHook() {}

  public static boolean isSwayingPlant(BlockState state) {
    if (state.is(BlockTags.FLOWERS)) return true;
    if (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)) return true;
    if (state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.DEAD_BUSH)) return true;
    if (state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)) return true;

    Block block = state.getBlock();
    if (block instanceof MushroomBlock || block instanceof FungusBlock) {
      return true;
    }
    return !(block instanceof HugeMushroomBlock)
    && (state.is(TAG_C_MUSHROOMS) || state.is(TAG_MC_MUSHROOMS));
  }

  public static boolean isCurrentThreadPlantSuppressed() {
    LongSet set = suppressedPlantBlocks;
    if (set.isEmpty()) return false;
    long packed = LeafPatchSwayHook.getThreadMeshPos();
    return packed != Long.MIN_VALUE && set.contains(packed);
  }

  public static void invalidateChunk(int cx, int cz) {
    removeCachedChunk(cx, cz);
    removeCachedChunk(cx - 1, cz);
    removeCachedChunk(cx + 1, cz);
    removeCachedChunk(cx, cz - 1);
    removeCachedChunk(cx, cz + 1);
    lastEvalX = Double.NaN;
  }

  private static void removeCachedChunk(int cx, int cz) {
    long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    CachedPlantChunk removed = CHUNK_CACHE.remove(key);
    if (removed != null) {
      for (PlantMesh plant : removed.plants) {
        for (long sec : plant.uniqueSections) {
          PENDING_DIRTY_SECTIONS.add(sec);
          DELAYED_DIRTY_SECTIONS.put(sec, 8);
        }
      }
    }
  }

  private static void evictFarChunks(int centerChunkX, int centerChunkZ, int keepRadius) {
    Iterator<Map.Entry<Long, CachedPlantChunk>> it = CHUNK_CACHE.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<Long, CachedPlantChunk> entry = it.next();
      long key = entry.getKey();
      int cx = (int) (key >> 32);
      int cz = (int) key;
      if (Math.abs(cx - centerChunkX) > keepRadius || Math.abs(cz - centerChunkZ) > keepRadius) {
        for (PlantMesh plant : entry.getValue().plants) {
          if (plant.active) {
            for (long sec : plant.uniqueSections) {
              PENDING_DIRTY_SECTIONS.add(sec);
            }
          }
        }
        it.remove();
      }
    }
  }

  private static void flushPendingSectionRebuilds(int maxPerFrame) {
    if (!DELAYED_DIRTY_SECTIONS.isEmpty()) {
      var delayedIt = DELAYED_DIRTY_SECTIONS.long2IntEntrySet().fastIterator();
      while (delayedIt.hasNext()) {
        var entry = delayedIt.next();
        int timer = entry.getIntValue() - 1;
        if (timer <= 0) {
          PENDING_DIRTY_SECTIONS.add(entry.getLongKey());
          delayedIt.remove();
        } else {
          entry.setValue(timer);
        }
      }
    }

    if (PENDING_DIRTY_SECTIONS.isEmpty()) return;
    var it = PENDING_DIRTY_SECTIONS.iterator();
    int rebuilt = 0;
    while (it.hasNext() && rebuilt < maxPerFrame) {
      long sec = it.nextLong();
      it.remove();
      SodiumSectionRebuildHelper.markSectionDirtyImmediate(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
      rebuilt++;
    }
  }

  public static void clear() {
    CHUNK_CACHE.clear();
    suppressedPlantBlocks = LongSets.EMPTY_SET;
    dirtySections.clear();
    PENDING_DIRTY_SECTIONS.clear();
    DELAYED_DIRTY_SECTIONS.clear();
    cachedLevel = null;
    lastEvalX = Double.NaN;
    lastPlantRadius = -1.0f;
    lastMaxPlants = -1;
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float simTicks
  ) {
    float swayRadius = AmbianceClientSettings.getPlantSwayRadius();
    int maxPlants = AmbianceClientSettings.getMaxSwayingPlants();
    if (swayRadius <= 0.0f || maxPlants <= 0) {
      if (!suppressedPlantBlocks.isEmpty()) {
        suppressedPlantBlocks = LongSets.EMPTY_SET;
        PENDING_DIRTY_SECTIONS.addAll(dirtySections);
        dirtySections.clear();
        DELAYED_DIRTY_SECTIONS.clear();
      }
      flushPendingSectionRebuilds(16);
      lastPlantRadius = 0.0f;
      return;
    }

    int chunkRadius = Math.max(1, Mth.ceil(swayRadius / 16.0f));
    if (level != cachedLevel) {
      clear();
      cachedLevel = level;
    }

    Vec3 camPos = camera.getPosition();
    int centerChunkX = Mth.floor(camPos.x) >> 4;
    int centerChunkZ = Mth.floor(camPos.z) >> 4;

    if (CHUNK_CACHE.size() > 256) {
      evictFarChunks(centerChunkX, centerChunkZ, chunkRadius + 3);
    }

    int buildBudget = 8;
    boolean builtAny = false;
    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        if (!CHUNK_CACHE.containsKey(key)) {
          if (buildBudget <= 0) continue;
          if (level.getChunkSource().getChunkNow(cx, cz) == null) continue;
          buildBudget--;
          CHUNK_CACHE.put(key, new CachedPlantChunk(buildChunkPlants(level, cx, cz)));
          builtAny = true;
        }
      }
    }

    double moveDx = camPos.x - lastEvalX;
    double moveDy = camPos.y - lastEvalY;
    double moveDz = camPos.z - lastEvalZ;
    float moveSpeed = AmbiancePlayerWake.horizSpeed;
    double evalThresholdSq = (moveSpeed > 0.65f) ? 36.0 : 9.0;
    if (builtAny || Double.isNaN(lastEvalX) || lastPlantRadius != swayRadius || lastMaxPlants != maxPlants
    || (moveDx * moveDx + moveDy * moveDy + moveDz * moveDz) >= evalThresholdSq) {
      lastEvalX = camPos.x;
      lastEvalY = camPos.y;
      lastEvalZ = camPos.z;
      lastPlantRadius = swayRadius;
      lastMaxPlants = maxPlants;
      updateActivePlantsAndSuppressedSet(centerChunkX, centerChunkZ, chunkRadius, camPos.x, camPos.y, camPos.z, swayRadius, maxPlants);
    }

    flushPendingSectionRebuilds(16);

    Vector3f look = camera.getLookVector();
    float lookHorizSq = look.x * look.x + look.z * look.z;
    boolean checkCone = lookHorizSq > 0.08f;
    float invLookHoriz = checkCone ? Mth.invSqrt(lookHorizSq) : 0.0f;
    float fwdX = look.x * invLookHoriz;
    float fwdZ = look.z * invLookHoriz;

    boolean canSeeSky = level.canSeeSky(BlockPos.containing(camPos));
    VertexConsumer vc = null;
    Matrix4f mat = poseStack.last().pose();

    float wakeMult = AmbianceClientSettings.getPlayerWakeMultiplier();
    boolean hasWake = AmbiancePlayerWake.valid && wakeMult > 0.0f;
    float pX = (float) AmbiancePlayerWake.posX;
    float pFeetY = (float) AmbiancePlayerWake.posY;
    float pZ = (float) AmbiancePlayerWake.posZ;
    float pVx = AmbiancePlayerWake.vx * wakeMult;
    float pVz = AmbiancePlayerWake.vz * wakeMult;
    float pSpeed = AmbiancePlayerWake.speed * wakeMult;
    for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
      int cz = centerChunkZ + dz;
      float chunkRelZ = (cz * 16 + 8.0f) - (float) camPos.z;
      for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
        int cx = centerChunkX + dx;
        float chunkRelX = (cx * 16 + 8.0f) - (float) camPos.x;
        float chunkDistSq = chunkRelX * chunkRelX + chunkRelZ * chunkRelZ;
        if (checkCone && chunkDistSq > 225.0f) {
          float dot = chunkRelX * fwdX + chunkRelZ * fwdZ;
          if (dot < 0.0f && (dot * dot) > (0.22f * chunkDistSq)) continue;
        }
        long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
        CachedPlantChunk cached = CHUNK_CACHE.get(key);
        if (cached == null || cached.plants.length == 0) continue;
        vc = renderChunkPlants(
          bufferSource, vc, mat, level, cached.plants, cx, cz,
          camPos.x, camPos.y, camPos.z, checkCone, fwdX, fwdZ,
          canSeeSky, simTicks, hasWake, wakeMult, pX, pFeetY, pZ, pVx, pVz, pSpeed
        );
      }
    }
    if (vc != null && bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RenderType.cutoutMipped());
    }
  }
  private static VertexConsumer renderChunkPlants(
    MultiBufferSource bufferSource,
    VertexConsumer vc,
    Matrix4f mat,
    ClientLevel level,
    PlantMesh[] plants,
    int cx, int cz,
    double camX, double camY, double camZ,
    boolean checkCone, float fwdX, float fwdZ,
    boolean canSeeSky, float simTicks,
    boolean hasWake, float wakeMult,
    float pX, float pFeetY, float pZ,
    float pVx, float pVz, float pSpeed
  ) {
    int subMask = 0;
    int chunkBaseX = cx << 4;
    int chunkBaseZ = cz << 4;
    for (PlantMesh plant : plants) {
      if (!plant.active) continue;
      float relX = (float) (plant.worldX + 0.5 - camX);
      float relZ = (float) (plant.worldZ + 0.5 - camZ);
      float hDistSq = relX * relX + relZ * relZ;
      if (checkCone && hDistSq > 16.0f) {
        float dot = relX * fwdX + relZ * fwdZ;
        if (dot < 0.0f && (dot * dot) > (0.18f * hDistSq)) continue;
      }
      if (vc == null) {
        vc = bufferSource.getBuffer(RenderType.cutoutMipped());
      }
      int subIdx = (((plant.worldZ & 15) >> 2) << 2) | ((plant.worldX & 15) >> 2);
      if ((subMask & (1 << subIdx)) == 0) {
        subMask |= (1 << subIdx);
        AmbianceFluidField.sampleVelocity(
          level,
          chunkBaseX + ((subIdx & 3) << 2) + 2.0f,
          plant.baseY + 0.5f,
          chunkBaseZ + ((subIdx >> 2) << 2) + 2.0f,
          simTicks,
          canSeeSky, false,
          FLUID_SAMPLE
        );
        CHUNK_WIND_X[subIdx] = FLUID_SAMPLE.x;
        CHUNK_WIND_Z[subIdx] = FLUID_SAMPLE.z;
      }
      float baseWindX = CHUNK_WIND_X[subIdx];
      float baseWindZ = CHUNK_WIND_Z[subIdx];
      float gust = 0.72f + 0.28f * Mth.sin(simTicks * 0.14f + plant.phaseOffset);
      float windX;
      float windZ;
      if (plant.isKelp) {
        windX = Mth.sin(simTicks * 0.065f + plant.phaseOffset) * 0.14f + baseWindX * 0.45f;
        windZ = Mth.cos(simTicks * 0.055f + plant.phaseOffset * 1.3f) * 0.14f + baseWindZ * 0.45f;
      } else {
        windX = Mth.clamp(baseWindX * 1.35f * gust, -0.14f, 0.14f);
        windZ = Mth.clamp(baseWindZ * 1.35f * gust, -0.14f, 0.14f);
      }
      float pushX = 0.0f;
      float pushZ = 0.0f;
      if (hasWake) {
        float pdx = (plant.worldX + 0.5f) - pX;
        float pdz = (plant.worldZ + 0.5f) - pZ;
        float brushR = plant.isKelp ? 3.8f : 3.2f;
        float brushDistSq = pdx * pdx + pdz * pdz;
        if (brushDistSq < brushR * brushR) {
          float plantTopY = plant.baseY + plant.totalHeight;
          float playerTopY = pFeetY + 1.85f;
          if (playerTopY >= plant.baseY - 0.2f && pFeetY <= plantTopY + 0.35f) {
            float hDist = Mth.sqrt(Math.max(1.0e-4f, brushDistSq));
            float prox = 1.0f - (hDist / brushR);
            float bendStrength = prox * prox * (plant.isKelp ? 0.52f : 0.44f) * wakeMult * (0.75f + Math.min(0.85f, pSpeed * 2.2f));
            float invD = 1.0f / hDist;
            pushX = (pdx * invD) * bendStrength + pVx * (0.55f * prox);
            pushZ = (pdz * invD) * bendStrength + pVz * (0.55f * prox);
          }
        }
      }
      emitBentPlantQuads(vc, mat, plant, camX, camY, camZ, windX, windZ, pushX, pushZ, simTicks);
    }
    return vc;
  }


  private static void emitBentPlantQuads(
    VertexConsumer vc,
    Matrix4f mat,
    PlantMesh plant,
    double camX, double camY, double camZ,
    float windX, float windZ,
    float pushX, float pushZ,
    float simTicks
  ) {
    float baseRelX = (float) (plant.worldX - camX);
    float baseRelY = (float) (plant.baseY - camY);
    float baseRelZ = (float) (plant.worldZ - camZ);
    float[] pos = plant.positions;
    float[] uvs = plant.uvs;
    int[] cols = plant.colors;
    int[] lights = plant.lights;
    float[] bendFactors = plant.bendFactors;
    float totalBendX = windX + pushX;
    float totalBendZ = windZ + pushZ;
    int segCount = bendFactors.length - 1;
    float prevDx = 0.0f;
    float prevDy = 0.0f;
    float prevDz = 0.0f;
    for (int s = 0; s < segCount; s++) {
      float topLy = s + 1.0f;
      float topFactor = bendFactors[s + 1];
      float topDx = totalBendX * topFactor;
      float topDz = totalBendZ * topFactor;
      if (plant.isKelp) {
        float hFrac = topLy / plant.totalHeight;
        float wavePhase = topLy * 0.85f - simTicks * 0.09f + plant.phaseOffset;
        topDx += Mth.sin(wavePhase) * 0.11f * hFrac;
        topDz += Mth.cos(wavePhase * 0.85f) * 0.11f * hFrac;
      }
      float topBendSq = topDx * topDx + topDz * topDz;
      float topDy = -Math.min(0.28f * topLy, topBendSq * 0.35f);
      int qStart = s * 4;
      int qEnd = qStart + 4;
      for (int q = qStart; q < qEnd; q++) {
        int pBase = q * 12;
        int uvBase = q * 8;
        int argb = cols[q];
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        int light = lights[q];
        vc.addVertex(mat, baseRelX + pos[pBase] + topDx,     baseRelY + pos[pBase + 1] + topDy,  baseRelZ + pos[pBase + 2] + topDz).setColor(r, g, b, 255).setUv(uvs[uvBase],     uvs[uvBase + 1]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
        vc.addVertex(mat, baseRelX + pos[pBase + 3] + prevDx, baseRelY + pos[pBase + 4] + prevDy, baseRelZ + pos[pBase + 5] + prevDz).setColor(r, g, b, 255).setUv(uvs[uvBase + 2], uvs[uvBase + 3]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
        vc.addVertex(mat, baseRelX + pos[pBase + 6] + prevDx, baseRelY + pos[pBase + 7] + prevDy, baseRelZ + pos[pBase + 8] + prevDz).setColor(r, g, b, 255).setUv(uvs[uvBase + 4], uvs[uvBase + 5]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
        vc.addVertex(mat, baseRelX + pos[pBase + 9] + topDx,  baseRelY + pos[pBase + 10] + topDy, baseRelZ + pos[pBase + 11] + topDz).setColor(r, g, b, 255).setUv(uvs[uvBase + 6], uvs[uvBase + 7]).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0.0f, 1.0f, 0.0f);
      }
      prevDx = topDx;
      prevDy = topDy;
      prevDz = topDz;
    }
  }
  private static void updateActivePlantsAndSuppressedSet(
    int centerChunkX, int centerChunkZ, int chunkRadius,
    double camX, double camY, double camZ,
    float swayRadius, int maxPlants
  ) {
    LongOpenHashSet nextSuppressed = new LongOpenHashSet(256);
    LongOpenHashSet nextSections = new LongOpenHashSet(16);
    int activeCount = 0;
    float swayRadiusSq = swayRadius * swayRadius;
    float keepRadius = swayRadius + 3.5f;
    float keepRadiusSq = keepRadius * keepRadius;
    for (int ring = 0; ring <= chunkRadius; ring++) {
      for (int dz = -ring; dz <= ring; dz++) {
        int cz = centerChunkZ + dz;
        for (int dx = -ring; dx <= ring; dx++) {
          if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
          int cx = centerChunkX + dx;
          long key = (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
          CachedPlantChunk cached = CHUNK_CACHE.get(key);
          if (cached == null || cached.plants.length == 0) continue;
          for (PlantMesh plant : cached.plants) {
            if (activeCount >= maxPlants) {
              plant.active = false;
              continue;
            }
            double dX = (plant.worldX + 0.5) - camX;
            double dY = (plant.baseY + plant.totalHeight * 0.5) - camY;
            double dZ = (plant.worldZ + 0.5) - camZ;
            double rSq = plant.active ? keepRadiusSq : swayRadiusSq;
            boolean inRange = (dX * dX + dY * dY + dZ * dZ) <= rSq;
            plant.active = inRange;
            if (inRange) {
              activeCount++;
              long[] blocks = plant.packedBlocks;
              for (int i = 0; i < blocks.length; i++) {
                nextSuppressed.add(blocks[i]);
              }
              for (long sec : plant.uniqueSections) {
                nextSections.add(sec);
              }
            }
          }
        }
      }
    }
    LongSet prevSuppressed = suppressedPlantBlocks;
    if (!nextSuppressed.equals(prevSuppressed)) {
      suppressedPlantBlocks = nextSuppressed;
      for (long sec : nextSections) {
        if (!dirtySections.contains(sec)) {
          PENDING_DIRTY_SECTIONS.add(sec);
          DELAYED_DIRTY_SECTIONS.put(sec, 4);
        }
      }
      for (long sec : dirtySections) {
        if (!nextSections.contains(sec)) {
          PENDING_DIRTY_SECTIONS.add(sec);
          DELAYED_DIRTY_SECTIONS.put(sec, 4);
        }
      }
      dirtySections = nextSections;
    }
  }

  private static PlantMesh[] buildChunkPlants(ClientLevel level, int cx, int cz) {
    Minecraft mc = Minecraft.getInstance();
    int baseX = cx << 4;
    int baseZ = cz << 4;

    List<PlantMesh> plants = new ArrayList<>();
    BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos abovePos = new BlockPos.MutableBlockPos();
    BlockPos.MutableBlockPos belowPos = new BlockPos.MutableBlockPos();

    for (int lz = 0; lz < 16; lz++) {
      int wz = baseZ + lz;
      for (int lx = 0; lx < 16; lx++) {
        int wx = baseX + lx;
        int topY = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
        if (topY <= level.getMinBuildHeight() + 1) continue;

        int scanBottom = Math.max(level.getMinBuildHeight() + 1, topY - 34);
        for (int wy = scanBottom; wy < topY; wy++) {
          cursor.set(wx, wy, wz);
          BlockState state = level.getBlockState(cursor);
          if (!isSwayingPlant(state)) continue;

          if (state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT)) {
            belowPos.set(wx, wy - 1, wz);
            BlockState belowState = level.getBlockState(belowPos);
            if (belowState.is(Blocks.KELP) || belowState.is(Blocks.KELP_PLANT)) {
              continue;
            }

            List<BlockState> segmentStates = new ArrayList<>();
            int stalkY = wy;
            while (stalkY < topY) {
              abovePos.set(wx, stalkY, wz);
              BlockState s = level.getBlockState(abovePos);
              if (!s.is(Blocks.KELP) && !s.is(Blocks.KELP_PLANT)) break;
              segmentStates.add(s);
              stalkY++;
            }

            int segCount = segmentStates.size();
            long[] packed = new long[segCount];
            for (int i = 0; i < segCount; i++) {
              packed[i] = BlockPos.asLong(wx, wy + i, wz);
            }

            plants.add(buildCrossColumnMesh(mc, level, wx, wy, wz, segmentStates, packed, true));
            wy += segCount - 1;
            continue;
          }

          if (state.getBlock() instanceof DoublePlantBlock) {
            if (state.hasProperty(DoublePlantBlock.HALF) && state.getValue(DoublePlantBlock.HALF) != DoubleBlockHalf.LOWER) {
              continue;
            }
            abovePos.set(wx, wy + 1, wz);
            BlockState upperState = level.getBlockState(abovePos);
            List<BlockState> segs = new ArrayList<>(2);
            segs.add(state);
            if (upperState.getBlock() instanceof DoublePlantBlock) {
              segs.add(upperState);
              long[] packed = new long[] { BlockPos.asLong(wx, wy, wz), BlockPos.asLong(wx, wy + 1, wz) };
              plants.add(buildCrossColumnMesh(mc, level, wx, wy, wz, segs, packed, false));
              wy++;
            } else {
              long[] packed = new long[] { BlockPos.asLong(wx, wy, wz) };
              plants.add(buildCrossColumnMesh(mc, level, wx, wy, wz, segs, packed, false));
            }
            continue;
          }

          List<BlockState> singleSeg = new ArrayList<>(1);
          singleSeg.add(state);
          long[] packed = new long[] { BlockPos.asLong(wx, wy, wz) };
          plants.add(buildCrossColumnMesh(mc, level, wx, wy, wz, singleSeg, packed, false));
        }
      }
    }

    if (plants.isEmpty()) {
      return EMPTY_PLANTS;
    }

    return plants.toArray(new PlantMesh[0]);
  }

  private static PlantMesh buildCrossColumnMesh(
    Minecraft mc,
    ClientLevel level,
    int wx, int baseY, int wz,
    List<BlockState> segmentStates,
    long[] packedBlocks,
    boolean isKelp
  ) {
    int segCount = segmentStates.size();
    int totalQuads = segCount * 4;

    float[] posArr = new float[totalQuads * 12];
    float[] uvArr = new float[totalQuads * 8];
    int[] colArr = new int[totalQuads];
    int[] lightArr = new int[totalQuads];

    long posSeed = Mth.getSeed(wx, 0, wz);
    float offX = (((posSeed & 0xFL) / 15.0f) - 0.5f) * 0.28f;
    float offZ = ((((posSeed >> 8) & 0xFL) / 15.0f) - 0.5f) * 0.28f;

    BlockPos.MutableBlockPos segPos = new BlockPos.MutableBlockPos();
    int qIdx = 0;

    for (int s = 0; s < segCount; s++) {
      BlockState state = segmentStates.get(s);
      segPos.set(wx, baseY + s, wz);

      TextureAtlasSprite sprite = mc.getModelManager()
          .getModel(BlockModelShaper.stateToModelLocation(state))
          .getParticleIcon(ModelData.EMPTY);

      int rawTint = mc.getBlockColors().getColor(state, level, segPos, 0);
      int argb = (rawTint == -1) ? 0xFFFFFFFF : (0xFF000000 | (rawTint & 0x00FFFFFF));
      int light = LevelRenderer.getLightColor(level, segPos);

      float u0 = sprite.getU0();
      float v0 = sprite.getV0();
      float u1 = sprite.getU1();
      float v1 = sprite.getV1();
      float[] uv = new float[] { u0, v0, u0, v1, u1, v1, u1, v0 };

      float y0 = (float) s;
      float y1 = y0 + 1.0f;
      float min = 0.15f;
      float max = 0.85f;

      qIdx = writeQuad(posArr, uvArr, colArr, lightArr, qIdx,
        min + offX, y1, min + offZ, min + offX, y0, min + offZ,
        max + offX, y0, max + offZ, max + offX, y1, max + offZ,
        uv, argb, light);
      qIdx = writeQuad(posArr, uvArr, colArr, lightArr, qIdx,
        max + offX, y1, max + offZ, max + offX, y0, max + offZ,
        min + offX, y0, min + offZ, min + offX, y1, min + offZ,
        uv, argb, light);

      qIdx = writeQuad(posArr, uvArr, colArr, lightArr, qIdx,
        min + offX, y1, max + offZ, min + offX, y0, max + offZ,
        max + offX, y0, min + offZ, max + offX, y1, min + offZ,
        uv, argb, light);
      qIdx = writeQuad(posArr, uvArr, colArr, lightArr, qIdx,
        max + offX, y1, min + offZ, max + offX, y0, min + offZ,
        min + offX, y0, max + offZ, min + offX, y1, max + offZ,
        uv, argb, light);
    }

    long hash = (wx * 73428767L) ^ (baseY * 19349663L) ^ (wz * 83492791L);
    float phaseOffset = ((hash & 0xFF) / 255.0f) * Mth.TWO_PI;

    return new PlantMesh(
      wx, baseY, wz,
      (float) segCount,
      phaseOffset,
      isKelp,
      packedBlocks,
      posArr, uvArr, colArr, lightArr
    );
  }


  private static int writeQuad(
    float[] posArr, float[] uvArr, int[] colArr, int[] lightArr,
    int qIdx,
    float x0, float y0, float z0,
    float x1, float y1, float z1,
    float x2, float y2, float z2,
    float x3, float y3, float z3,
    float[] uv, int argb, int light
  ) {
    int pBase = qIdx * 12;
    posArr[pBase]      = x0; posArr[pBase + 1]  = y0; posArr[pBase + 2]  = z0;
    posArr[pBase + 3]  = x1; posArr[pBase + 4]  = y1; posArr[pBase + 5]  = z1;
    posArr[pBase + 6]  = x2; posArr[pBase + 7]  = y2; posArr[pBase + 8]  = z2;
    posArr[pBase + 9]  = x3; posArr[pBase + 10] = y3; posArr[pBase + 11] = z3;
    System.arraycopy(uv, 0, uvArr, qIdx * 8, 8);
    colArr[qIdx] = argb;
    lightArr[qIdx] = light;
    return qIdx + 1;
  }
  private static final class PlantMesh {
    final int worldX;
    final int baseY;
    final int worldZ;
    final float totalHeight;
    final float phaseOffset;
    final boolean isKelp;
    final long[] packedBlocks;
    final long[] uniqueSections;
    final float[] bendFactors;
    final float[] positions;
    final float[] uvs;
    final int[] colors;
    final int[] lights;
    boolean active;
    PlantMesh(
      int worldX, int baseY, int worldZ,
      float totalHeight, float phaseOffset, boolean isKelp,
      long[] packedBlocks,
      float[] positions, float[] uvs, int[] colors, int[] lights
    ) {
      this.worldX = worldX;
      this.baseY = baseY;
      this.worldZ = worldZ;
      this.totalHeight = totalHeight;
      this.phaseOffset = phaseOffset;
      this.isKelp = isKelp;
      this.packedBlocks = packedBlocks;
      LongOpenHashSet secSet = new LongOpenHashSet(2);
      for (int i = 0; i < packedBlocks.length; i++) {
        secSet.add(SectionPos.blockToSection(packedBlocks[i]));
      }
      this.uniqueSections = secSet.toLongArray();
      int segCount = packedBlocks.length;
      this.bendFactors = new float[segCount + 1];
      float invH = 1.0f / Math.max(1.0f, totalHeight);
      for (int s = 0; s <= segCount; s++) {
        float hFrac = Mth.clamp(s * invH, 0.0f, 1.0f);
        this.bendFactors[s] = hFrac * Mth.sqrt(hFrac);
      }
      this.positions = positions;
      this.uvs = uvs;
      this.colors = colors;
      this.lights = lights;
    }
  }
  private record CachedPlantChunk(PlantMesh[] plants) {}
}
