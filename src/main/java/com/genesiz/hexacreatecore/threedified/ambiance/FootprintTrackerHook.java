package com.genesiz.hexacreatecore.threedified.ambiance;

import com.genesiz.hexacreatecore.HexaCreateCore;
import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

@EventBusSubscriber(modid = HexaCreateCore.MODID, value = Dist.CLIENT)
public final class FootprintTrackerHook {

  private static final int MAX_FOOTPRINTS = 256;
  private static final float MAX_RENDER_DIST_SQ = 48.0f * 48.0f;

  // Fixed-size ring buffer of ground footprints (zero per-frame heap allocations)
  private static final double[] FP_X = new double[MAX_FOOTPRINTS];
  private static final double[] FP_Y = new double[MAX_FOOTPRINTS];
  private static final double[] FP_Z = new double[MAX_FOOTPRINTS];
  private static final float[] FP_YAW_RAD = new float[MAX_FOOTPRINTS];
  private static final int[] FP_RGB = new int[MAX_FOOTPRINTS];
  private static final long[] FP_SPAWN_TICK = new long[MAX_FOOTPRINTS];
  private static final int[] FP_MAX_LIFE = new int[MAX_FOOTPRINTS];
  private static final boolean[] FP_IS_LEFT = new boolean[MAX_FOOTPRINTS];
  private static int writeCursor = 0;

  private static final Map<Integer, PlayerFootState> PLAYER_STATES = new HashMap<>(8);
  private static ClientLevel cachedLevel = null;

  private static final PoseStack MODEL_PROBE_STACK = new PoseStack();
  private static final Vector3f PROBE_SOLE = new Vector3f();
  private static final Vector3f PROBE_TOE = new Vector3f();

  private FootprintTrackerHook() {}

  public static void clear() {
    for (int i = 0; i < MAX_FOOTPRINTS; i++) {
      FP_MAX_LIFE[i] = 0;
    }
    PLAYER_STATES.clear();
    cachedLevel = null;
  }

  /**
   * Dynamically captures live world-space foot coordinates and yaw directly from the player's
   * rendered PlayerModel (works with resource packs, EMF, and custom player animations).
   */
  @SubscribeEvent
  public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
    Player player = event.getEntity();
    if (!(player instanceof AbstractClientPlayer clientPlayer)) return;
    if (!(player.level() instanceof ClientLevel level)) return;
    if (player.isSpectator() || player.isSwimming() || player.isFallFlying()) return;

    PlayerRenderer renderer = event.getRenderer();
    PlayerModel<AbstractClientPlayer> model = renderer.getModel();
    float partialTick = event.getPartialTick();

    Vec3 interpPos = player.getPosition(partialTick);
    float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);

    PlayerFootState state = PLAYER_STATES.computeIfAbsent(player.getId(), id -> new PlayerFootState());
    state.lastModelCaptureTick = level.getGameTime();

    // Sample Left & Right leg ModelParts in world space
    sampleLegWorldTransform(interpPos, bodyYaw, player.isCrouching(), model.leftLeg, PROBE_SOLE, PROBE_TOE);
    double leftX = PROBE_SOLE.x;
    double leftY = PROBE_SOLE.y;
    double leftZ = PROBE_SOLE.z;
    float leftYaw = (float) Math.atan2(PROBE_TOE.x - PROBE_SOLE.x, PROBE_TOE.z - PROBE_SOLE.z);

    sampleLegWorldTransform(interpPos, bodyYaw, player.isCrouching(), model.rightLeg, PROBE_SOLE, PROBE_TOE);
    double rightX = PROBE_SOLE.x;
    double rightY = PROBE_SOLE.y;
    double rightZ = PROBE_SOLE.z;
    float rightYaw = (float) Math.atan2(PROBE_TOE.x - PROBE_SOLE.x, PROBE_TOE.z - PROBE_SOLE.z);

    processDynamicFootSample(level, player, state, true, leftX, leftY, leftZ, leftYaw);
    processDynamicFootSample(level, player, state, false, rightX, rightY, rightZ, rightYaw);
  }

  private static void sampleLegWorldTransform(
    Vec3 playerPos,
    float bodyYaw,
    boolean crouching,
    ModelPart legPart,
    Vector3f outSoleWorld,
    Vector3f outToeWorld
  ) {
    MODEL_PROBE_STACK.pushPose();
    // Match LivingEntityRenderer / PlayerRenderer world-to-model transform
    MODEL_PROBE_STACK.mulPose(Axis.YP.rotationDegrees(180.0f - bodyYaw));
    MODEL_PROBE_STACK.scale(-0.9375f, -0.9375f, 0.9375f);
    MODEL_PROBE_STACK.translate(0.0f, -1.501f, 0.0f);
    if (crouching) {
      MODEL_PROBE_STACK.translate(0.0f, 0.125f, 0.0f);
    }

    legPart.translateAndRotate(MODEL_PROBE_STACK);

    Matrix4f mat = MODEL_PROBE_STACK.last().pose();
    // Bottom center of the leg model (12 model units down = 0.75 blocks) and toe tip (+2.5 units forward)
    outSoleWorld.set(0.0f, 0.75f, 0.0f);
    outToeWorld.set(0.0f, 0.75f, 0.16f);
    mat.transformPosition(outSoleWorld);
    mat.transformPosition(outToeWorld);

    outSoleWorld.add((float) playerPos.x, (float) playerPos.y, (float) playerPos.z);
    outToeWorld.add((float) playerPos.x, (float) playerPos.y, (float) playerPos.z);
    MODEL_PROBE_STACK.popPose();
  }

  private static void processDynamicFootSample(
    ClientLevel level,
    Player player,
    PlayerFootState state,
    boolean isLeft,
    double footX, double footY, double footZ,
    float footYawRad
  ) {
    double groundY = findGroundSurfaceY(level, footX, footY, footZ, player);
    if (Double.isNaN(groundY)) {
      if (isLeft) state.leftPlanted = false;
      else state.rightPlanted = false;
      return;
    }

    double heightAboveGround = footY - groundY;
    boolean isTouching = player.onGround() && heightAboveGround <= 0.11;

    boolean wasPlanted = isLeft ? state.leftPlanted : state.rightPlanted;
    double lastX = isLeft ? state.lastLeftX : state.lastRightX;
    double lastZ = isLeft ? state.lastLeftZ : state.lastRightZ;
    long lastTick = isLeft ? state.lastLeftTick : state.lastRightTick;
    long now = level.getGameTime();

    if (isTouching) {
      double dx = footX - lastX;
      double dz = footZ - lastZ;
      double movedSq = dx * dx + dz * dz;

      // Require a full stride (>= 0.62 blocks) and >= 5 ticks since this foot's last print
      if ((!wasPlanted || movedSq >= (0.62 * 0.62)) && (now - lastTick) >= 5L && movedSq >= (0.28 * 0.28)) {
        trySpawnFootprint(level, player, footX, groundY, footZ, footYawRad, isLeft);
        if (isLeft) {
          state.leftPlanted = true;
          state.lastLeftX = footX;
          state.lastLeftZ = footZ;
          state.lastLeftTick = now;
        } else {
          state.rightPlanted = true;
          state.lastRightX = footX;
          state.lastRightZ = footZ;
          state.lastRightTick = now;
        }
      }
    } else if (heightAboveGround > 0.14 || !player.onGround()) {
      if (isLeft) state.leftPlanted = false;
      else state.rightPlanted = false;
    }
  }

  /**
   * First-person fallback when the local player's third-person model is not rendered.
   */
  private static void updateFirstPersonFallback(ClientLevel level, Player player, float partialTick) {
    if (player == null || !player.onGround() || player.isSpectator() || player.isSwimming()) return;

    PlayerFootState state = PLAYER_STATES.computeIfAbsent(player.getId(), id -> new PlayerFootState());
    long now = level.getGameTime();
    // Skip fallback if the 3D PlayerModel already captured this player within the last 2 ticks
    if (now - state.lastModelCaptureTick <= 2L) return;

    float walkDist = Mth.lerp(partialTick, player.walkDistO, player.walkDist);
    if (walkDist - state.lastWalkDist < 0.62f) return;
    state.lastWalkDist = walkDist;

    Vec3 pos = player.getPosition(partialTick);
    float bodyYawRad = (float) Math.toRadians(Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot));
    float forwardX = -Mth.sin(bodyYawRad);
    float forwardZ = Mth.cos(bodyYawRad);
    float rightX = Mth.cos(bodyYawRad);
    float rightZ = Mth.sin(bodyYawRad);

    boolean isLeft = state.nextStepLeft;
    state.nextStepLeft = !isLeft;
    float sideSign = isLeft ? -0.115f : 0.115f;

    double footX = pos.x + rightX * sideSign + forwardX * 0.06f;
    double footZ = pos.z + rightZ * sideSign + forwardZ * 0.06f;
    double groundY = findGroundSurfaceY(level, footX, pos.y, footZ, player);
    if (!Double.isNaN(groundY)) {
      float yawRad = (float) Math.atan2(forwardX, forwardZ);
      trySpawnFootprint(level, player, footX, groundY, footZ, yawRad, isLeft);
    }
  }

  private static double findGroundSurfaceY(ClientLevel level, double wx, double wy, double wz, Player player) {
    int bx = Mth.floor(wx);
    int bz = Mth.floor(wz);
    int startY = Mth.floor(wy + 0.35);

    BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    for (int dy = 0; dy <= 1; dy++) {
      int y = startY - dy;
      probe.set(bx, y, bz);
      BlockState state = level.getBlockState(probe);
      if (state.isAir()) continue;

      if (NaturalGroundClassifier.isNaturalGround(level, probe, state, player)) {
        // Exact visual top height for snow layers (1..8 layers = 0.125..1.0) and carpets (0.0625)
        if (state.hasProperty(net.minecraft.world.level.block.SnowLayerBlock.LAYERS)) {
          int layers = state.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS);
          return y + (layers * 0.125);
        }
        if (state.is(net.minecraft.tags.BlockTags.WOOL_CARPETS)
            || state.getBlock() instanceof net.minecraft.world.level.block.CarpetBlock) {
          return y + 0.0625;
        }

        double maxY = state.getShape(level, probe).max(Direction.Axis.Y);
        if (maxY <= 0.0 || Double.isInfinite(maxY)) maxY = 1.0;
        return y + maxY;
      }
      return Double.NaN;
    }
    return Double.NaN;
  }

  private static void trySpawnFootprint(
    ClientLevel level,
    Player player,
    double x, double groundY, double z,
    float yawRad,
    boolean isLeft
  ) {
    BlockPos groundPos = BlockPos.containing(x, groundY - 0.05, z);
    BlockState state = level.getBlockState(groundPos);
    if (!NaturalGroundClassifier.isNaturalGround(level, groundPos, state, player)) return;

    int rgb = NaturalGroundClassifier.sampleFootprintRgb(level, groundPos, state);
    long now = level.getGameTime();
    // Footprints last ~10 seconds in dry weather and wash away twice as fast in rain
    int lifeTicks = level.isRainingAt(groundPos.above()) ? 100 : 210;
    int idx = writeCursor;
    writeCursor = (writeCursor + 1) % MAX_FOOTPRINTS;
    FP_X[idx] = x;
    FP_Y[idx] = groundY + 0.006;
    FP_Z[idx] = z;
    FP_YAW_RAD[idx] = yawRad;
    FP_RGB[idx] = rgb;
    FP_SPAWN_TICK[idx] = now;
    FP_MAX_LIFE[idx] = lifeTicks;
    FP_IS_LEFT[idx] = isLeft;
  }

  public static void render(
    PoseStack poseStack,
    MultiBufferSource bufferSource,
    ClientLevel level,
    Camera camera,
    float partialTick
  ) {
    if (level != cachedLevel) {
      clear();
      cachedLevel = level;
    }
    Minecraft mc = Minecraft.getInstance();
    if (mc.player != null) {
      updateFirstPersonFallback(level, mc.player, partialTick);
    }
    Vec3 camPos = camera.getPosition();
    long now = level.getGameTime();
    boolean anyRendered = false;
    VertexConsumer vc = null;
    Matrix4f mat = poseStack.last().pose();
    for (int i = 0; i < MAX_FOOTPRINTS; i++) {
      int maxLife = FP_MAX_LIFE[i];
      if (maxLife <= 0) continue;
      long spawn = FP_SPAWN_TICK[i];
      float age = (float) (now - spawn) + partialTick;
      if (age >= maxLife || age < 0.0f) {
        FP_MAX_LIFE[i] = 0;
        continue;
      }
      float rx = (float) (FP_X[i] - camPos.x);
      float ry = (float) (FP_Y[i] - camPos.y);
      float rz = (float) (FP_Z[i] - camPos.z);
      float distSq = rx * rx + ry * ry + rz * rz;
      if (distSq >= MAX_RENDER_DIST_SQ) continue;
      // Smooth fade over the footprint's lifetime + distance fade
      float lifeT = 1.0f - (age / maxLife);
      float fade = lifeT * (0.45f + 0.55f * lifeT);
      float distFade = Mth.clamp(1.0f - (distSq / MAX_RENDER_DIST_SQ), 0.0f, 1.0f);
      int alpha = Math.round(135.0f * fade * distFade);
      if (alpha <= 2) continue;
      if (!anyRendered) {
        anyRendered = true;
        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        vc = bufferSource.getBuffer(RawGeometry.AMBIANCE_VOLUMETRIC);
      }
      int col = (FP_RGB[i] & 0x00FFFFFF) | (alpha << 24);
      float yaw = FP_YAW_RAD[i];
      float sinY = Mth.sin(yaw);
      float cosY = Mth.cos(yaw);
      // Forward (toe) and right axes of the foot
      float fwdX = sinY;
      float fwdZ = cosY;
      float rightX = cosY;
      float rightZ = -sinY;

      // Exact Minecraft 4x4-pixel player leg sole (0.25 x 0.25 blocks -> halfW = 0.125f)
      float halfW = 0.125f;
      emitFootQuad(
        vc, mat, rx, ry, rz,
        fwdX, fwdZ, rightX, rightZ,
        halfW, halfW,
        -halfW, halfW,
        col
      );
    }
    if (anyRendered) {
      if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
        bs.endBatch(RawGeometry.AMBIANCE_VOLUMETRIC);
      }
      RenderSystem.depthMask(true);
      RenderSystem.enableCull();
    }
  }
  private static void emitFootQuad(
    VertexConsumer vc, Matrix4f mat,
    float cx, float cy, float cz,
    float fwdX, float fwdZ, float rightX, float rightZ,
    float fFront, float wFront,
    float fBack, float wBack,
    int col
  ) {
    float x0 = cx + fwdX * fFront + rightX * wFront;
    float z0 = cz + fwdZ * fFront + rightZ * wFront;
    float x1 = cx + fwdX * fFront - rightX * wFront;
    float z1 = cz + fwdZ * fFront - rightZ * wFront;
    float x2 = cx + fwdX * fBack - rightX * wBack;
    float z2 = cz + fwdZ * fBack - rightZ * wBack;
    float x3 = cx + fwdX * fBack + rightX * wBack;
    float z3 = cz + fwdZ * fBack + rightZ * wBack;
    RawGeometry.vertex(vc, mat, x0, cy, z0, col);
    RawGeometry.vertex(vc, mat, x1, cy, z1, col);
    RawGeometry.vertex(vc, mat, x2, cy, z2, col);
    RawGeometry.vertex(vc, mat, x3, cy, z3, col);
  }

  private static final class PlayerFootState {
    long lastModelCaptureTick = Long.MIN_VALUE;
    boolean leftPlanted = false;
    boolean rightPlanted = false;
    double lastLeftX = -999999.0;
    double lastLeftZ = -999999.0;
    double lastRightX = -999999.0;
    double lastRightZ = -999999.0;
    long lastLeftTick = -100L;
    long lastRightTick = -100L;
    float lastWalkDist = 0.0f;
    boolean nextStepLeft = true;
  }
}
