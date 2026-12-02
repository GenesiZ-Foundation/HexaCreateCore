package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.LumenLiquidDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.hooks.LumenBasinShaderHook;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.LumenLightPillarDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.SpiralGalaxyVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.VolumetricHook;
import com.mojang.blaze3d.systems.RenderSystem;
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
    if (!(level.getBlockEntity(pos) instanceof TileLumenArray arr)) return false;
    if (level.getBlockEntity(pos.above()) instanceof TileLumenArray) return false;
    Optional<LumenStack> opt = extractContainedLumen(arr.getTileData());
    return opt.isPresent() && opt.get().getLumen() == targetLumen;
  }

  public static void renderArrayVisuals(
    TileLumenArray array, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, int packedLight
  ) {
    Level level = array.getLevel();
    if (level == null) return;

    float distScale = com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings.getAstralVfxDistanceScale();
    float maxCullDist = 64.0f * distScale;
    float basinDist = 24.0f * distScale;

    BlockPos pos = array.getBlockPos();
    Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    double dx = (pos.getX() + 0.5) - camPos.x;
    double dy = (pos.getY() + 0.5) - camPos.y;
    double dz = (pos.getZ() + 0.5) - camPos.z;
    double distSq = dx * dx + dy * dy + dz * dz;
    if (distSq > (double) (maxCullDist * maxCullDist)) return;

    Optional<LumenStack> optLumen = extractContainedLumen(array.getTileData());
    if (optLumen.isEmpty()) return;

    Lumen lumen = optLumen.get().getLumen();
    if (lumen == null || lumen == LumenAS.NONE.get()) return;

    float filled = Mth.clamp(array.getTileData().getLumenFilledPercentage(), 0.0f, 1.0f);
    if (filled <= 0.005f) return;

    int tier = getLumenTier(lumen);
    float timeSec = (level.getGameTime() + partialTick) * 0.05f;
    ColorWrapper cw = lumen.getColor(level, pos);
    int baseRgb = (tier == 4)
      ? Mth.hsvToRgb((timeSec * 0.18f) % 1.0f, 0.85f, 1.0f)
      : ((cw != null) ? (cw.getColor() & 0x00FFFFFF) : 0x7CE8FF);

    if (distSq <= (double) (basinDist * basinDist)) {
      FluidTankView tank = array.getTileData().getFluidTank();
      FluidStack containedFluid = tank.getFluidInTank(0);
      if (!containedFluid.isEmpty() && tank.getTankCapacity(0) > 0) {
        float fluidFill = Mth.clamp((float) containedFluid.getAmount() / (float) tank.getTankCapacity(0), 0.0f, 1.0f);
        boolean isAlchemy = array instanceof TileLumenAlchemyArray;
        float tankSizePx = isAlchemy ? 8.0f : 6.0f;
        float tankMaxHPx = isAlchemy ? 15.5f : 13.0f;
        float minXZ = 0.5f - (tankSizePx * 0.5f) / 16.0f + 0.002f;
        float maxXZ = 0.5f + (tankSizePx * 0.5f) / 16.0f - 0.002f;
        float yTop = (6.0f / 16.0f) + fluidFill * ((tankMaxHPx - 6.0f) / 16.0f);

        LumenBasinShaderHook.bind(new LumenLiquidDictionary(baseRgb, tier == 4))
          .bounds(minXZ, maxXZ, 6.0f / 16.0f, yTop)
          .seed(pos.getX(), pos.getZ())
          .render(poseStack, bufferSource, timeSec);
      }
    }

    if (level.getBlockEntity(pos.above()) instanceof TileLumenArray) {
      return;
    }

    renderTopVolumetrics(level, pos, lumen, tier, filled, baseRgb, distSq, distScale, poseStack, bufferSource, timeSec);
  }

  private static void renderTopVolumetrics(
    Level level, BlockPos pos, Lumen lumen, int tier, float filled, int baseRgb,
    double distSq, float distScale, PoseStack poseStack, MultiBufferSource bufferSource, float timeSec
  ) {
    LongOpenHashSet visited = new LongOpenHashSet(32);
    LongArrayFIFOQueue queue = new LongArrayFIFOQueue(32);
    long startKey = pos.asLong();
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

    int spanX = maxX - minX + 1;
    int spanZ = maxZ - minZ + 1;
    boolean isCluster = (spanX >= 2 && spanZ >= 2 && visited.size() >= 4);

    if (isCluster && (pos.getX() != leaderX || pos.getZ() != leaderZ)) {
      return;
    }

    float nearDist = 22.0f * distScale;
    boolean nearLod = distSq <= (double) (nearDist * nearDist);

    if (isCluster) {
      float relCenterX = (float) (sumX / visited.size()) - pos.getX();
      float relCenterZ = (float) (sumZ / visited.size()) - pos.getZ();
      float radiusX = spanX * 0.54f;
      float radiusZ = spanZ * 0.54f;
      float clusterScale = Mth.clamp((float) Math.sqrt(Math.min(spanX, spanZ) * 0.5f), 1.15f, 2.35f);
      float galaxyY = 1.56f + Mth.sin(timeSec * 1.4f) * 0.03f;
      float starY = galaxyY + 0.18f * clusterScale;

      renderVolumetricTierStars(poseStack, bufferSource, relCenterX, starY, relCenterZ, tier, filled, baseRgb, clusterScale, timeSec);

      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);

      var galaxyDict = new SpiralGalaxyVolumetricDictionary(baseRgb, tier == 4, tier);
      VolumetricHook.bind(galaxyDict)
        .at(relCenterX, galaxyY, relCenterZ)
        .autoFlush(false)
        .renderSpiralGalaxy(
          poseStack, bufferSource,
          radiusX, radiusZ, 0.22f * clusterScale,
          nearLod ? 96 : 64, nearLod ? 18 : 12, nearLod ? 3 : 2,
          timeSec
        );
    } else {
      float cy = 1.54f + Mth.sin(timeSec * 1.8f) * 0.022f;
      renderVolumetricTierStars(poseStack, bufferSource, 0.5f, cy, 0.5f, tier, filled, baseRgb, 1.0f, timeSec);

      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);

      if (filled >= 0.8f) {
        int pillarShells = nearLod ? 4 : 3;
        int pillarSlices = nearLod ? 6 : 4;
        float strength = Mth.clamp((filled - 0.8f) / 0.2f, 0.35f, 1.0f);
        float d = 5.0f / 16.0f;
        float[] cxArr = { 0.5f - d, 0.5f + d, 0.5f - d, 0.5f + d };
        float[] czArr = { 0.5f - d, 0.5f - d, 0.5f + d, 0.5f + d };
        for (int c = 0; c < 4; c++) {
          var pillarDict = new LumenLightPillarDictionary(baseRgb, tier == 4, strength, c * 0.25f);
          VolumetricHook.bind(pillarDict)
            .at(cxArr[c], 1.002f, czArr[c])
            .autoFlush(false)
            .renderLightPillar(poseStack, bufferSource, 0.234f, 0.52f + 0.12f * strength, pillarShells, pillarSlices, timeSec);
        }
      }
    }

    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }
    RenderSystem.depthMask(true);
    RenderSystem.enableCull();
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
      // Compact rainbow spiral galaxy around the Tier 4 Prismatic star with sparse star grains
      RenderSystem.enableDepthTest();
      RenderSystem.enableBlend();
      RenderSystem.defaultBlendFunc();
      RenderSystem.disableCull();
      RenderSystem.depthMask(false);

      float ringR = 0.64f * s;
      var rainbowGalaxy = new SpiralGalaxyVolumetricDictionary(baseRgb, true, 4);
      VolumetricHook.bind(rainbowGalaxy)
        .at(cx, cy - 0.05f * s, cz)
        .maxStars(8)
        .autoFlush(false)
        .renderSpiralGalaxy(
          ps, bufferSource,
          ringR, ringR, 0.11f * s,
          64, 12, 2,
          timeSec * 1.35f
        );

      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.DIALOGUE_SOLID);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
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

