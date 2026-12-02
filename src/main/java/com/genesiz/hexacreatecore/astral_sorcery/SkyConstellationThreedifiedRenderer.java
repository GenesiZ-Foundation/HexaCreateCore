package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.SkyConstellationRayDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.SkyConstellationStarDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.VolumetricHook;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import hellfirepvp.astralsorcery.client.sky.constellation.SkyConstellationPosition;
import hellfirepvp.astralsorcery.client.sky.constellation.SkyConstellationPositionLoader;
import hellfirepvp.astralsorcery.client.sky.constellation.SkyConstellationRenderer;
import hellfirepvp.astralsorcery.client.sky.constellation.SkyConstellationRenderer.ConstellationDrawInformation;
import hellfirepvp.astralsorcery.client.sky.constellation.SkyConstellationRenderer.ConstellationMapping;
import hellfirepvp.astralsorcery.client.util.EffectUtil;
import hellfirepvp.astralsorcery.common.constellation.BaseConstellation;
import hellfirepvp.astralsorcery.common.constellation.DebugConstellation;
import hellfirepvp.astralsorcery.common.constellation.level.LevelSkyContext;
import hellfirepvp.astralsorcery.common.constellation.level.LevelSkyHandler;
import hellfirepvp.astralsorcery.common.constellation.star.StarConnection;
import hellfirepvp.astralsorcery.common.constellation.star.StarLocation;
import hellfirepvp.astralsorcery.common.lib.RegistriesAS;
import hellfirepvp.astralsorcery.common.util.ColorUtil;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import hellfirepvp.astralsorcery.common.util.data.FloatPoint;
import hellfirepvp.astralsorcery.common.util.data.IntPoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SkyConstellationThreedifiedRenderer {

  private static final float SKY_DOME_RADIUS = 100.0f;
  private static final float YAW_PER_X_COORD = -0.38f;
  private static final float PITCH_PER_Y_COORD = 0.38f;

  private static volatile List<ConstellationMapping> latestMappings = Collections.emptyList();

  private SkyConstellationThreedifiedRenderer() {}

  public static List<ConstellationMapping> getLatestMappings() {
    return latestMappings;
  }

  public static void render(PoseStack pose, ClientLevel level, float partialTick, Runnable skyFogSetup) {
    float rainClear = 1.0f - level.getRainLevel(partialTick);
    float rawStarBrightness = level.getStarBrightness(partialTick) * rainClear;
    if (rawStarBrightness <= 0.01f) {
      latestMappings = Collections.emptyList();
      return;
    }
    float nightAlpha = Mth.clamp(rawStarBrightness * 2.0f, 0.0f, 1.0f);

    Player player = Minecraft.getInstance().player;
    if (player == null) return;

    List<ConstellationMapping> activeMappings = buildDynamicMappings(level, partialTick);
    latestMappings = activeMappings;
    if (activeMappings.isEmpty()) return;

    Minecraft mc = Minecraft.getInstance();
    MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
    float timeSec = (level.getGameTime() + partialTick) * 0.05f;

    FogRenderer.setupNoFog();

    float nightSkyDeg = (level.getTimeOfDay(partialTick) * 360.0f) + 180.0f;
    pose.pushPose();
    pose.mulPose(Axis.YP.rotationDegrees(-90.0f));
    pose.mulPose(Axis.XP.rotationDegrees(nightSkyDeg));

    for (ConstellationMapping mapping : activeMappings) {
      BaseConstellation cst = mapping.getConstellation();
      ConstellationDrawInformation info = mapping.getDrawInfo();
      boolean discovered = info.discovered();
      boolean seen = info.seen();

      ColorWrapper cstWrap = cst.getConstellationColor();
      int cstRgb = (cstWrap != null) ? (cstWrap.getColor() & 0x00FFFFFF) : 0x8CC8FF;
      int drawRgb;
      if (discovered) {
        drawRgb = cstRgb;
      } else if (seen) {
        drawRgb = ColorUtil.blendColors(ColorWrapper.WHITE, cstWrap != null ? cstWrap : ColorWrapper.WHITE, 0.55f).getColor() & 0x00FFFFFF;
      } else {
        drawRgb = 0xDCEBFF;
      }

      Map<StarLocation, FloatPoint> starPoints = mapping.getRenderedStars();

      // 1) Volumetric Constellation Rays (shown once discovered)
      if (discovered) {
        int rayIdx = 0;
        for (StarConnection conn : cst.getStarConnections()) {
          FloatPoint p0 = starPoints.get(conn.getLeft());
          FloatPoint p1 = starPoints.get(conn.getRight());
          if (p0 == null || p1 == null) continue;

          RandomSource rand = RandomSource.create(conn.getLeft().hashCode() * 31L ^ conn.getRight().hashCode() * 31L);
          float flickerSpeed = 0.02f + rand.nextFloat() * 0.04f;
          float flicker = EffectUtil.flicker(flickerSpeed, partialTick);
          float rayAlpha = Mth.clamp((flicker * 0.35f + 0.65f) * nightAlpha * 0.94f, 0.0f, 1.0f);
          if (rayAlpha <= 0.01f) continue;

          Vector3f v0 = skyAnglesToVec(p0.x(), p0.y(), SKY_DOME_RADIUS);
          Vector3f v1 = skyAnglesToVec(p1.x(), p1.y(), SKY_DOME_RADIUS);

          float horizonFade = computeHorizonFade(v0, v1, nightSkyDeg);
          float finalRayAlpha = rayAlpha * horizonFade;
          if (finalRayAlpha <= 0.01f) continue;

          float rayRadius = 0.24f + 0.10f * finalRayAlpha;
          var rayDict = new SkyConstellationRayDictionary(drawRgb, (rayIdx++) * 0.31f, finalRayAlpha);
          VolumetricHook.bind(rayDict)
            .renderType(RawGeometry.SKY_CONSTELLATION)
            .autoFlush(false)
            .renderConstellationRay(pose, bufferSource, v0.x, v0.y, v0.z, v1.x, v1.y, v1.z, rayRadius, 3, 6, timeSec);
        }
      }

      // 2) Tumbling 3D 6-Branch Stepped Voxel Stars (2x smaller crisp scale)
      float baseBranchLen = discovered ? 1.28f : (seen ? 1.02f : 0.78f);
      for (Map.Entry<StarLocation, FloatPoint> entry : starPoints.entrySet()) {
        StarLocation starLoc = entry.getKey();
        FloatPoint sp = entry.getValue();

        RandomSource rand = RandomSource.create(sp.hashCode() * 31L);
        float flickerSpeed = 0.02f + rand.nextFloat() * 0.04f;
        float flicker = EffectUtil.flicker(flickerSpeed, partialTick);
        float starAlpha = Mth.clamp((flicker * 0.40f + 0.60f) * nightAlpha, 0.0f, 1.0f);
        if (starAlpha <= 0.01f) continue;

        Vector3f sv = skyAnglesToVec(sp.x(), sp.y(), SKY_DOME_RADIUS);
        float horizonFade = computePointHorizonFade(sv, nightSkyDeg);
        float finalStarAlpha = starAlpha * horizonFade;
        if (finalStarAlpha <= 0.01f) continue;

        int h = (starLoc.x() * 73856093) ^ (starLoc.y() * 19349663) ^ cst.hashCode();
        float seedPhase = (h & 0xFFFF) / 65535.0f;
        float speedX = (((h >>> 4) & 0xFF) / 127.5f - 1.0f) * 0.75f;
        float speedY = (((h >>> 12) & 0xFF) / 127.5f - 1.0f) * 0.90f;
        float speedZ = (((h >>> 20) & 0xFF) / 127.5f - 1.0f) * 0.70f;
        if (Math.abs(speedY) < 0.25f) speedY = (speedY >= 0 ? 0.45f : -0.45f);

        float branchLen = baseBranchLen * (0.78f + 0.22f * finalStarAlpha);
        float baseRad = branchLen * 0.26f;

        pose.pushPose();
        pose.translate(sv.x, sv.y, sv.z);
        pose.mulPose(Axis.YP.rotation(seedPhase * Mth.TWO_PI + timeSec * speedY));
        pose.mulPose(Axis.XP.rotation(seedPhase * 3.1f + timeSec * speedX));
        pose.mulPose(Axis.ZP.rotation(seedPhase * 5.2f + timeSec * speedZ));

        var starDict = new SkyConstellationStarDictionary(drawRgb, seedPhase, finalStarAlpha);
        VolumetricHook.bind(starDict)
          .renderType(RawGeometry.SKY_CONSTELLATION)
          .at(0.0f, 0.0f, 0.0f)
          .autoFlush(false)
          .renderSixBranchStar(pose, bufferSource, branchLen, baseRad, 3, timeSec);
        pose.popPose();
      }
    }

    pose.popPose();

    bufferSource.endBatch(RawGeometry.SKY_CONSTELLATION);
    if (skyFogSetup != null) {
      skyFogSetup.run();
    }
  }

  private static List<ConstellationMapping> buildDynamicMappings(ClientLevel level, float partialTick) {
    List<ConstellationMapping> result = new ArrayList<>();

    List<SkyConstellationPosition> basePositions = SkyConstellationPositionLoader.getInstance().getPositions();
    LevelSkyContext ctx = LevelSkyHandler.getContext(level).orElse(null);

    List<BaseConstellation> active = (ctx != null)
    ? new ArrayList<>(ctx.getConstellationHandler().getActiveConstellations())
    : new ArrayList<>();

    boolean debugMode = SkyConstellationPositionLoader.getInstance().renderDebug();
    if (debugMode) {
      DebugConstellation debugCst = DebugConstellation.create();
      active = new ArrayList<>();
      for (int i = 0; i < Math.max(1, basePositions.size()); i++) {
        active.add(debugCst);
      }
    } else if (active.isEmpty()) {
      int moonPhase = level.getMoonPhase();
      for (BaseConstellation cst : RegistriesAS.REGISTRY_CONSTELLATIONS) {
        if (cst instanceof DebugConstellation) continue;
        int phaseStart = Math.floorMod(cst.hashCode(), 8);
        int delta = Math.floorMod(moonPhase - phaseStart, 8);
        if (delta < 5) {
          active.add(cst);
        }
      }
    }

    if (active.isEmpty()) return result;

    long worldSeed = (ctx != null) ? ctx.getEffectSeed() : 0x5A3C9E17L;
    int moonPhase = level.getMoonPhase();
    float nightSkyDeg = (level.getTimeOfDay(partialTick) * 360.0f) + 180.0f;

    int count = active.size();
    FloatPoint[] seededSlots = computeSeededHighSkySlots(count, worldSeed, moonPhase);
    for (int i = 0; i < count; i++) {
      BaseConstellation cst = active.get(i);
      FloatPoint center = seededSlots[i];
      ConstellationDrawInformation info = debugMode
      ? new ConstellationDrawInformation(cst, true, true)
      : ConstellationDrawInformation.of(cst);
      DynamicConstellationMapping mapping = new DynamicConstellationMapping(info, center);
      for (StarLocation starPos : cst.getStars()) {
        IntPoint offsetStar = starPos.asPoint().subtract(16, 16);
        float pitch = Mth.clamp(center.y() + offsetStar.y() * PITCH_PER_Y_COORD, 28.0f, 82.0f);
        float yaw = center.x() + adjustYaw(offsetStar.x() * YAW_PER_X_COORD, pitch);
        FloatPoint starPoint = new FloatPoint(yaw, pitch);
        FloatPoint viewRotated = computeAstrolabeProjectedAngles(yaw, pitch, nightSkyDeg);
        mapping.putStar(starPos, starPoint, viewRotated);
      }
      result.add(mapping);
    }
    return Collections.unmodifiableList(result);
  }
  private static FloatPoint[] computeSeededHighSkySlots(int count, long seed, int moonPhase) {
    FloatPoint[] slots = new FloatPoint[count];
    long baseHash = seed ^ (seed >>> 33);
    float seedAzimuthOffset = ((baseHash & 0xFFFFL) / 65535.0f) * 360.0f;
    float moonPhaseDrift = (moonPhase / 8.0f) * 45.0f;
    float step = 360.0f / Math.max(1, count);
    for (int i = 0; i < count; i++) {
      long slotHash = (baseHash * 6364136223846793005L) + (i * 1442695040888963407L) + (moonPhase * 2654435761L);
      float jitterYaw = (((slotHash >>> 8) & 0xFFL) / 255.0f - 0.5f) * (step * 0.42f);
      float pitchNorm = ((slotHash >>> 20) & 0xFFL) / 255.0f;
      float yaw = (seedAzimuthOffset + moonPhaseDrift + (i * step) + jitterYaw) % 360.0f;
      if (yaw < 0.0f) yaw += 360.0f;
      float pitch = Mth.lerp(pitchNorm, 48.0f, 76.0f);
      slots[i] = new FloatPoint(yaw, pitch);
    }
    return slots;
  }
  private static Vector3f skyAnglesToVec(float yawDeg, float pitchDeg, float radius) {
    float yawRad = yawDeg * Mth.DEG_TO_RAD;
    float pitchRad = pitchDeg * Mth.DEG_TO_RAD;
    float sinP = Mth.sin(pitchRad);
    float cosP = Mth.cos(pitchRad);
    float sinY = Mth.sin(yawRad);
    float cosY = Mth.cos(yawRad);
    float lx = -radius * sinP;
    float ly = radius * cosP;
    return new Vector3f(lx * cosY, ly, -lx * sinY);
  }

  /**
  Computes the exact (yaw360, pitch) produced by RenderAstrolabeOverlay.getProjectedAngles
  for a star rendered at (yawDeg, pitchDeg) under rotateY(-90) * rotateX(nightSkyDeg).
  */
  private static FloatPoint computeAstrolabeProjectedAngles(float yawDeg, float pitchDeg, float nightSkyDeg) {
    Vector3f v = skyAnglesToVec(yawDeg, pitchDeg, 1.0f);
    v.rotateX(nightSkyDeg * Mth.DEG_TO_RAD);
    v.rotateY(-90.0f * Mth.DEG_TO_RAD);

    float worldPitch = -(float) Math.toDegrees(Math.asin(Mth.clamp(v.y, -1.0f, 1.0f)));
    float worldYaw = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
    worldYaw = ((worldYaw % 360.0f) + 360.0f) % 360.0f;
    return new FloatPoint(worldYaw, worldPitch);
  }


  private static float computePointHorizonFade(Vector3f localPos, float nightSkyDeg) {
    Vector3f worldDir = new Vector3f(localPos);
    worldDir.rotateX(nightSkyDeg * Mth.DEG_TO_RAD);
    worldDir.rotateY(-90.0f * Mth.DEG_TO_RAD);
    float normY = worldDir.y / SKY_DOME_RADIUS;
    return Mth.clamp((normY - 0.02f) / 0.18f, 0.0f, 1.0f);
  }
  private static float computeHorizonFade(Vector3f v0, Vector3f v1, float nightSkyDeg) {
    return Math.min(computePointHorizonFade(v0, nightSkyDeg), computePointHorizonFade(v1, nightSkyDeg));
  }
  private static float adjustYaw(float yaw, float atPitch) {
    float scaleFactor = (float) Math.pow(Math.max(1.0f - atPitch / 80.0f, 0.0f), 3);
    return yaw + (yaw * (scaleFactor * 4.5f));
  }
  private static final class DynamicConstellationMapping extends ConstellationMapping {
    private final Map<StarLocation, FloatPoint> localStars = new HashMap<>();
    private final Map<StarLocation, FloatPoint> viewStars = new HashMap<>();
    DynamicConstellationMapping(ConstellationDrawInformation drawInfo, FloatPoint center) {
      super(drawInfo, center);
    }
    void putStar(StarLocation star, FloatPoint localPos, FloatPoint playerViewPos) {
      this.localStars.put(star, localPos);
      this.viewStars.put(star, playerViewPos);
    }
    @Override
    public Map<StarLocation, FloatPoint> getRenderedStars() {
      return Collections.unmodifiableMap(this.localStars);
    }
    @Override
    public Map<StarLocation, FloatPoint> getPlayerViewRenderedStars() {
      return Collections.unmodifiableMap(this.viewStars);
    }
  }
}
