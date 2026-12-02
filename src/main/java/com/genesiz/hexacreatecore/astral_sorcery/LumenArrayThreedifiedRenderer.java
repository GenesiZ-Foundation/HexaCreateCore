package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.ThreedifiedProfiler;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.LumenLiquidDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.hooks.LumenBasinShaderHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.LumenLightPillarDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.SpiralGalaxyVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.VolumetricHook;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import hellfirepvp.astralsorcery.common.lib.LumenAS;
import hellfirepvp.astralsorcery.common.lumen.Lumen;
import hellfirepvp.astralsorcery.common.lumen.LumenPrismatic;
import hellfirepvp.astralsorcery.common.lumen.LumenStack;
import hellfirepvp.astralsorcery.common.tile.TileLumenAlchemyArray;
import hellfirepvp.astralsorcery.common.tile.TileLumenArray;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import hellfirepvp.astralsorcery.common.util.tank.FluidTankView;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidStack;

import java.lang.reflect.Method;
import java.util.Optional;

public final class LumenArrayThreedifiedRenderer {

  private static Method getContainedLumenMethod;
  private static boolean reflectionInit = false;

  private record ClusterInfo(long leaderKey, float centerX, float centerZ, int spanX, int spanZ, int size) {}

  private record ArrayTickState(
    Lumen lumen,
    int tier,
    float filled,
    int fixedRgb,
    boolean hasArrayAbove,
    float fluidFill,
    boolean isAlchemy
  ) {}

  private static final ArrayTickState EMPTY_STATE = new ArrayTickState(null, 0, 0.0f, 0, false, 0.0f, false);
  private static final Long2ObjectOpenHashMap<ArrayTickState> STATE_CACHE = new Long2ObjectOpenHashMap<>(512);
  private static final Long2ObjectOpenHashMap<ClusterInfo> CLUSTER_CACHE = new Long2ObjectOpenHashMap<>(256);

  private static Level cachedTickLevel = null;
  private static long cachedGameTick = Long.MIN_VALUE;

  private static final float PILLAR_D = 5.0f / 16.0f;
  private static final float[] PILLAR_CX = { 0.5f - PILLAR_D, 0.5f + PILLAR_D, 0.5f - PILLAR_D, 0.5f + PILLAR_D };
  private static final float[] PILLAR_CZ = { 0.5f - PILLAR_D, 0.5f - PILLAR_D, 0.5f + PILLAR_D, 0.5f + PILLAR_D };

  private LumenArrayThreedifiedRenderer() {}

  @SuppressWarnings("unchecked")
  public static Optional<LumenStack> extractContainedLumen(TileLumenArray.Data data) {
    try {
      if (!reflectionInit) {
        reflectionInit = true;
        getContainedLumenMethod = TileLumenArray.Data.class.getDeclaredMethod("getContainedLumen");
        getContainedLumenMethod.setAccessible(true);
      }
      if (getContainedLumenMethod != null) {
        return (Optional<LumenStack>) getContainedLumenMethod.invoke(data);
      }
    } catch (Throwable ignored) {}
    return Optional.empty();
  }

  public static boolean hasLumen(TileLumenArray array) {
    return array != null && extractContainedLumen(array.getTileData()).isPresent();
  }

  public static int getLumenTier(Lumen lumen) {
    if (lumen == null || lumen == LumenAS.NONE.get()) return 0;
    if (lumen instanceof LumenPrismatic || lumen == LumenAS.PRISMATIC.get()) return 4;
    if (lumen == LumenAS.DYNAMIS.get() || lumen == LumenAS.AION.get()
        || lumen == LumenAS.HYLE.get() || lumen == LumenAS.AKASHA.get()) return 3;
    if (lumen == LumenAS.SOLYN.get() || lumen == LumenAS.NULLAE.get()
        || lumen == LumenAS.VIREL.get() || lumen == LumenAS.CALDOR.get()) return 2;
    return 1;
  }

  private static boolean isTopExposedSameLumen(Level level, BlockPos pos, Lumen targetLumen) {
    ArrayTickState st = STATE_CACHE.get(pos.asLong());
    if (st != null) {
      return st.lumen == targetLumen && !st.hasArrayAbove;
    }
    if (!(level.getBlockEntity(pos) instanceof TileLumenArray arr)) return false;
    if (level.getBlockEntity(pos.above()) instanceof TileLumenArray) return false;
    Optional<LumenStack> opt = extractContainedLumen(arr.getTileData());
    return opt.isPresent() && opt.get().getLumen() == targetLumen;
  }

  private static ArrayTickState getOrComputeTickState(Level level, TileLumenArray array, BlockPos pos) {
    long gameTime = level.getGameTime();
    if (level != cachedTickLevel || gameTime != cachedGameTick) {
      cachedTickLevel = level;
      cachedGameTick = gameTime;
      STATE_CACHE.clear();
      CLUSTER_CACHE.clear();
    }

    long key = pos.asLong();
    ArrayTickState cached = STATE_CACHE.get(key);
    if (cached != null) {
      return cached;
    }

    Optional<LumenStack> optLumen = extractContainedLumen(array.getTileData());
    if (optLumen.isEmpty()) {
      STATE_CACHE.put(key, EMPTY_STATE);
      return EMPTY_STATE;
    }

    Lumen lumen = optLumen.get().getLumen();
    if (lumen == null || lumen == LumenAS.NONE.get()) {
      STATE_CACHE.put(key, EMPTY_STATE);
      return EMPTY_STATE;
    }

    float filled = Mth.clamp(array.getTileData().getLumenFilledPercentage(), 0.0f, 1.0f);
    if (filled <= 0.005f) {
      STATE_CACHE.put(key, EMPTY_STATE);
      return EMPTY_STATE;
    }

    int tier = getLumenTier(lumen);
    ColorWrapper cw = lumen.getColor(level, pos);
    int fixedRgb = (cw != null) ? (cw.getColor() & 0x00FFFFFF) : 0x7CE8FF;
    boolean hasArrayAbove = level.getBlockEntity(pos.above()) instanceof TileLumenArray;

    float fluidFill = 0.0f;
    FluidTankView tank = array.getTileData().getFluidTank();
    FluidStack containedFluid = tank.getFluidInTank(0);
    if (!containedFluid.isEmpty() && tank.getTankCapacity(0) > 0) {
      fluidFill = Mth.clamp((float) containedFluid.getAmount() / (float) tank.getTankCapacity(0), 0.0f, 1.0f);
    }

    ArrayTickState state = new ArrayTickState(
      lumen, tier, filled, fixedRgb, hasArrayAbove, fluidFill, array instanceof TileLumenAlchemyArray
    );
    STATE_CACHE.put(key, state);
    return state;
  }

  public static void renderArrayVisuals(
    TileLumenArray array, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight
  ) {
    long tProf = ThreedifiedProfiler.start();
    try {
      Level level = array.getLevel();
      if (level == null) return;

      float distScale = AmbianceClientSettings.getAstralVfxDistanceScale();
      float maxCullDist = 64.0f * distScale;

      BlockPos pos = array.getBlockPos();
      Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
      double dx = (pos.getX() + 0.5) - camPos.x;
      double dy = (pos.getY() + 0.5) - camPos.y;
      double dz = (pos.getZ() + 0.5) - camPos.z;
      double distSq = dx * dx + dy * dy + dz * dz;
      if (distSq > (double) (maxCullDist * maxCullDist)) return;

      ArrayTickState state = getOrComputeTickState(level, array, pos);
      if (state.lumen == null) return;

      float timeSec = (level.getGameTime() + partialTick) * 0.05f;
      int baseRgb = (state.tier == 4)
      ? Mth.hsvToRgb((timeSec * 0.18f) % 1.0f, 0.85f, 1.0f)
      : state.fixedRgb;

      float basinDist = 24.0f * distScale;
      if (state.fluidFill > 0.0f && distSq <= (double) (basinDist * basinDist)) {
        long tBasin = ThreedifiedProfiler.start();
        float tankSizePx = state.isAlchemy ? 8.0f : 6.0f;
        float tankMaxHPx = state.isAlchemy ? 15.5f : 13.0f;
        float minXZ = 0.5f - (tankSizePx * 0.5f) / 16.0f + 0.002f;
        float maxXZ = 0.5f + (tankSizePx * 0.5f) / 16.0f - 0.002f;
        float yTop = (6.0f / 16.0f) + state.fluidFill * ((tankMaxHPx - 6.0f) / 16.0f);
        int basinGrid = (distSq <= 49.0) ? 3 : ((distSq <= 196.0) ? 2 : 1);

        LumenBasinShaderHook.bind(new LumenLiquidDictionary(baseRgb, state.tier == 4))
          .bounds(minXZ, maxXZ, 6.0f / 16.0f, yTop)
          .seed(pos.getX(), pos.getZ())
          .lod(basinGrid, !state.hasArrayAbove)
          .render(poseStack, bufferSource, timeSec);
        ThreedifiedProfiler.stop("LumenBasin", tBasin);
      }

      if (state.hasArrayAbove) {
        return;
      }

      renderTopVolumetrics(
        level, pos, state.lumen, state.tier, state.filled, baseRgb, distSq, distScale, poseStack, bufferSource, timeSec
      );
    } finally {
      ThreedifiedProfiler.stop("LumenArrays", tProf);
    }
  }

  private static void renderTopVolumetrics(
    Level level, BlockPos pos, Lumen lumen, int tier, float filled, int baseRgb,
    double distSq, float distScale, PoseStack poseStack, MultiBufferSource bufferSource, float timeSec
  ) {
    long startKey = pos.asLong();
    ClusterInfo info = CLUSTER_CACHE.get(startKey);
    if (info == null) {
      LongOpenHashSet visited = new LongOpenHashSet(32);
      LongArrayFIFOQueue queue = new LongArrayFIFOQueue(32);
      visited.add(startKey);
      queue.enqueue(startKey);

      int minX = pos.getX(), maxX = pos.getX();
      int minZ = pos.getZ(), maxZ = pos.getZ();
      int leaderX = minX, leaderZ = minZ;
      double sumX = 0.0, sumZ = 0.0;
      int yLevel = pos.getY();
      BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();

      while (!queue.isEmpty() && visited.size() < 512) {
        long cur = queue.dequeueLong();
        int cx = BlockPos.getX(cur);
        int cz = BlockPos.getZ(cur);
        sumX += cx + 0.5;
        sumZ += cz + 0.5;
        if (cx < minX) minX = cx;
        if (cx > maxX) maxX = cx;
        if (cz < minZ) minZ = cz;
        if (cz > maxZ) maxZ = cz;
        if (cx < leaderX || (cx == leaderX && cz < leaderZ)) {
          leaderX = cx;
          leaderZ = cz;
        }
        int[] ox = { -1, 1, 0, 0 };
        int[] oz = { 0, 0, -1, 1 };
        for (int d = 0; d < 4; d++) {
          int nx = cx + ox[d];
          int nz = cz + oz[d];
          long nKey = BlockPos.asLong(nx, yLevel, nz);
          if (!visited.contains(nKey)) {
            probe.set(nx, yLevel, nz);
            if (isTopExposedSameLumen(level, probe, lumen)) {
              visited.add(nKey);
              queue.enqueue(nKey);
            }
          }
        }
      }
      long leaderKey = BlockPos.asLong(leaderX, yLevel, leaderZ);
      info = new ClusterInfo(
        leaderKey,
      (float) (sumX / visited.size()),
      (float) (sumZ / visited.size()),
        maxX - minX + 1,
        maxZ - minZ + 1,
        visited.size()
      );
      var it = visited.iterator();
      while (it.hasNext()) {
        CLUSTER_CACHE.put(it.nextLong(), info);
      }
    }
    boolean isCluster = (info.spanX >= 2 && info.spanZ >= 2 && info.size >= 4);
    if (isCluster && startKey != info.leaderKey) {
      return;
    }
    float nearDist = 20.0f * distScale;
    boolean nearLod = distSq <= (double) (nearDist * nearDist);
    if (isCluster) {
      float relCenterX = info.centerX - pos.getX();
      float relCenterZ = info.centerZ - pos.getZ();
      float radiusX = info.spanX * 0.54f;
      float radiusZ = info.spanZ * 0.54f;
      float clusterScale = Mth.clamp((float) Math.sqrt(Math.min(info.spanX, info.spanZ) * 0.5f), 1.15f, 2.35f);
      float galaxyY = 1.56f + Mth.sin(timeSec * 1.4f) * 0.03f;
      float starY = galaxyY + 0.18f * clusterScale;
      renderVolumetricTierStars(poseStack, bufferSource, relCenterX, starY, relCenterZ, tier, filled, baseRgb, clusterScale, timeSec);
      var galaxyDict = new SpiralGalaxyVolumetricDictionary(baseRgb, tier == 4, tier);
      VolumetricHook.bind(galaxyDict)
        .renderType(RawGeometry.ASTRAL_VOLUMETRIC)
        .at(relCenterX, galaxyY, relCenterZ)
        .autoFlush(false)
        .renderSpiralGalaxy(
          poseStack, bufferSource,
          radiusX, radiusZ, 0.22f * clusterScale,
          nearLod ? 48 : 32, nearLod ? 10 : 7, 2,
          timeSec
        );
    } else {
      float cy = 1.54f + Mth.sin(timeSec * 1.8f) * 0.022f;
      renderVolumetricTierStars(poseStack, bufferSource, 0.5f, cy, 0.5f, tier, filled, baseRgb, 1.0f, timeSec);
      float pillarMaxDist = 20.0f * distScale;
      if (filled > 0.05f && distSq <= (double) (pillarMaxDist * pillarMaxDist)) {
        boolean closePillar = distSq <= (double) ((10.0f * distScale) * (10.0f * distScale));
        int pillarShells = closePillar ? 3 : 2;
        int pillarSlices = closePillar ? 5 : 3;
        float strength = Mth.clamp(0.35f + 0.65f * filled, 0.35f, 1.0f);
        float pillarH = 0.44f + 0.20f * filled;
        for (int c = 0; c < 4; c++) {
          var pillarDict = new LumenLightPillarDictionary(baseRgb, tier == 4, strength, c * 0.25f);
          VolumetricHook.bind(pillarDict)
            .renderType(RawGeometry.ASTRAL_VOLUMETRIC)
            .at(PILLAR_CX[c], 1.002f, PILLAR_CZ[c])
            .autoFlush(false)
            .renderLightPillar(poseStack, bufferSource, 0.234f, pillarH, pillarShells, pillarSlices, timeSec);
        }
      }
    }
  }
  private static void renderVolumetricTierStars(
    PoseStack ps, MultiBufferSource bufferSource, float cx, float cy, float cz,
    int tier, float filled, int baseRgb, float clusterScale, float timeSec
  ) {
    float s = Mth.lerp(filled, 0.52f, 1.0f) * clusterScale;
    if (tier == 3) {
      float orbitR = 0.34f * s;
      float ang = timeSec * 1.65f;
      renderSingleSolarCube(ps, bufferSource,
        cx - Mth.cos(ang) * (orbitR * 0.24f), cy, cz - Mth.sin(ang) * (orbitR * 0.24f),
        0.155f * s, 0.068f * s, tier, baseRgb, timeSec, 1.0f);
      renderSingleSolarCube(ps, bufferSource,
        cx + Mth.cos(ang) * (orbitR * 0.88f), cy + Mth.sin(ang * 2.0f) * (0.06f * s), cz + Mth.sin(ang) * (orbitR * 0.88f),
        0.080f * s, 0.038f * s, tier, baseRgb, -timeSec * 1.8f, 1.4f);
      return;
    }
    float coreHalf = ((tier == 1) ? 0.130f : ((tier == 2) ? 0.168f : 0.205f)) * s;
    float corona = ((tier == 1) ? 0.055f : ((tier == 2) ? 0.080f : 0.105f)) * s;
    float starY = (tier == 4) ? (cy + 0.06f * s) : cy;
    renderSingleSolarCube(ps, bufferSource, cx, starY, cz, coreHalf, corona, tier, baseRgb, timeSec, 1.0f);
    if (tier == 4) {
      float ringR = 0.64f * s;
      var rainbowGalaxy = new SpiralGalaxyVolumetricDictionary(baseRgb, true, 4);
      VolumetricHook.bind(rainbowGalaxy)
        .renderType(RawGeometry.ASTRAL_VOLUMETRIC)
        .at(cx, cy - 0.05f * s, cz)
        .maxStars(8)
        .autoFlush(false)
        .renderSpiralGalaxy(
          ps, bufferSource,
          ringR, ringR, 0.11f * s,
          36, 8, 2,
          timeSec * 1.35f
        );
    }
  }
  private static void renderSingleSolarCube(
    PoseStack ps, MultiBufferSource bufferSource,
    float x, float y, float z, float coreHalf, float corona, int tier, int baseRgb, float timeSec, float spinMult
  ) {
    ps.pushPose();
    ps.translate(x, y, z);
    ps.mulPose(Axis.YP.rotation(timeSec * 0.85f * spinMult));
    ps.mulPose(Axis.XP.rotation(timeSec * 0.52f * spinMult));
    LumenSolarCubeRenderer.render(ps, bufferSource, coreHalf, corona, tier, baseRgb, timeSec);
    ps.popPose();
  }
}
