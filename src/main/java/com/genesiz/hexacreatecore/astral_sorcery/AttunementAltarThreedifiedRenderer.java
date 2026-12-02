package com.genesiz.hexacreatecore.astral_sorcery;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.volumetrics.dictionaries.SpiralGalaxyVolumetricDictionary;
import com.genesiz.hexacreatecore.threedified.volumetrics.hooks.VolumetricHook;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import hellfirepvp.astralsorcery.common.constellation.BaseConstellation;
import hellfirepvp.astralsorcery.common.recipe.attunement.AttunementRecipe;
import hellfirepvp.astralsorcery.common.recipe.attunement.ItemAttunementRecipe;
import hellfirepvp.astralsorcery.common.recipe.attunement.PlayerAttunementRecipe;
import hellfirepvp.astralsorcery.common.tile.TileAttunementAltar;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;

public final class AttunementAltarThreedifiedRenderer {

  private static Field activeTickField;
  private static boolean reflectionInit = false;

  private AttunementAltarThreedifiedRenderer() {}

  private static int extractRecipeTick(AttunementRecipe.Active<?, ?> active) {
    try {
      if (!reflectionInit) {
        reflectionInit = true;
        activeTickField = AttunementRecipe.Active.class.getDeclaredField("tick");
        activeTickField.setAccessible(true);
      }
      if (activeTickField != null) {
        return activeTickField.getInt(active);
      }
    } catch (Throwable ignored) {}
    return 0;
  }

  public static void renderAttunementGalaxies(
    TileAttunementAltar altar,
    float partialTick,
    PoseStack poseStack,
    MultiBufferSource bufferSource
  ) {
    Level level = altar.getLevel();
    if (level == null || !altar.canPlayConstellationEffects(level)) return;

    AttunementRecipe.Active<?, ?> active = altar.getTileData().getActiveRecipe().orElse(null);
    if (active == null) return;

    BaseConstellation cst = active.getConstellation();
    if (cst == null) return;

    float distScale = com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings.getAstralVfxDistanceScale();
    float maxDist = 64.0f * distScale;
    BlockPos pos = altar.getBlockPos();
    Vec3 camPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
    double dx = (pos.getX() + 0.5) - camPos.x;
    double dy = (pos.getY() + 0.5) - camPos.y;
    double dz = (pos.getZ() + 0.5) - camPos.z;
    double distSq = dx * dx + dy * dy + dz * dz;
    if (distSq > (double) (maxDist * maxDist)) return;

    ColorWrapper cstCol = cst.getConstellationColor();
    int cstRgb = (cstCol != null) ? (cstCol.getColor() & 0x00FFFFFF) : 0x8CC8FF;
    float timeSec = (level.getGameTime() + partialTick) * 0.05f;
    float tickF = Math.max(0.0f, extractRecipeTick(active) + partialTick);
    boolean nearLod = distSq <= (double) ((24.0f * distScale) * (24.0f * distScale));

    RenderSystem.enableDepthTest();
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.disableCull();
    RenderSystem.depthMask(false);

    if (active instanceof ItemAttunementRecipe.Active) {
      // Item Attunement (500 ticks): cleanly growing & shrinking 3D spiral galaxy around the floating item
      float progress = Mth.clamp(tickF / 500.0f, 0.0f, 1.0f);
      float envelope = Mth.sin(progress * Mth.PI); // Smooth 0 -> 1 -> 0 growth/shrink curve
      float breathe = 0.86f + 0.14f * Mth.sin(timeSec * 3.2f);
      float radius = (0.45f + 3.45f * envelope) * breathe;
      float alpha = Mth.clamp(envelope * 1.35f, 0.0f, 1.0f);

      if (alpha > 0.01f && radius > 0.08f) {
        var galaxyDict = new SpiralGalaxyVolumetricDictionary(cstRgb, false, 4, alpha);
        VolumetricHook.bind(galaxyDict)
          .at(0.5f, 1.35f, 0.5f)
          .maxStars(nearLod ? 32 : 18)
          .autoFlush(false)
          .renderSpiralGalaxy(
            poseStack, bufferSource,
            radius, radius, 0.18f + 0.14f * envelope,
            nearLod ? 84 : 56, nearLod ? 16 : 10, nearLod ? 3 : 2,
            timeSec * 1.45f
          );
      }
    } else if (active instanceof PlayerAttunementRecipe.Active) {
      // Player Attunement (800 ticks): repeating expanding galaxy waves that grow outward and fade away cleanly
      float totalProgress = Mth.clamp(tickF / 800.0f, 0.0f, 1.0f);
      // Smoothly fade out the entire effect over the final 10% when attunement finishes
      float endFade = Mth.clamp((1.0f - totalProgress) / 0.10f, 0.0f, 1.0f);
      endFade = endFade * endFade * (3.0f - 2.0f * endFade);

      if (endFade > 0.01f) {
        float cycleTicks = 140.0f;
        for (int wave = 0; wave < 2; wave++) {
          float shifted = tickF + wave * (cycleTicks * 0.5f);
          float cycleT = (shifted % cycleTicks) / cycleTicks;

          float grow = 1.0f - (1.0f - cycleT) * (1.0f - cycleT);
          float radius = 0.65f + 5.65f * grow;

          float fadeIn = Mth.clamp(cycleT / 0.18f, 0.0f, 1.0f);
          float fadeOut = Mth.clamp((1.0f - cycleT) / 0.45f, 0.0f, 1.0f);
          float waveAlpha = (fadeIn * fadeIn * (3.0f - 2.0f * fadeIn))
                          * (fadeOut * fadeOut * (3.0f - 2.0f * fadeOut))
                          * endFade * 0.92f;

          if (waveAlpha > 0.01f) {
            var galaxyDict = new SpiralGalaxyVolumetricDictionary(cstRgb, false, 4, waveAlpha);
            VolumetricHook.bind(galaxyDict)
              .at(0.5f, 1.15f + 0.35f * cycleT, 0.5f)
              .maxStars(nearLod ? 28 : 16)
              .autoFlush(false)
              .renderSpiralGalaxy(
                poseStack, bufferSource,
                radius, radius, 0.22f * (0.6f + 0.4f * grow),
                nearLod ? 84 : 56, nearLod ? 16 : 10, nearLod ? 3 : 2,
                timeSec * 1.25f + wave * 1.57f
              );
          }
        }
      }
    }

    if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
      bs.endBatch(RawGeometry.DIALOGUE_SOLID);
    }
    RenderSystem.depthMask(true);
    RenderSystem.enableCull();
  }
}
