package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.astral_sorcery.AttunementAltarThreedifiedRenderer;
import hellfirepvp.astralsorcery.client.effect.EffectHelper;
import hellfirepvp.astralsorcery.client.effect.EntityVisualFX;
import hellfirepvp.astralsorcery.client.effect.function.FXAlphaFunction;
import hellfirepvp.astralsorcery.client.effect.function.FXColorFunction;
import hellfirepvp.astralsorcery.client.lib.EffectTemplatesAS;
import hellfirepvp.astralsorcery.common.constellation.BaseConstellation;
import hellfirepvp.astralsorcery.common.recipe.attunement.ItemAttunementRecipe;
import hellfirepvp.astralsorcery.common.tile.TileAttunementAltar;
import hellfirepvp.astralsorcery.common.util.VectorUtil;
import hellfirepvp.astralsorcery.common.util.data.ColorWrapper;
import hellfirepvp.astralsorcery.common.util.data.Vector3;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ItemAttunementRecipe.Active.class, remap = false)
public abstract class AstralItemAttunementMixin {

  @Unique
  private static final RandomSource HEXA_RAND = RandomSource.create();

  @Inject(method = "spawnActiveEffects", at = @At("HEAD"), cancellable = true)
  private void hexacreatecore$spawnItemAttunementWithPerimeter(
      TileAttunementAltar altar, BaseConstellation cst, CallbackInfo ci) {
    ItemAttunementRecipe.Active self = (ItemAttunementRecipe.Active) (Object) this;
    int tick = AttunementAltarThreedifiedRenderer.getRecipeTick(self);

    FXColorFunction<?> beamColor = FXColorFunction.constant(ColorWrapper.WHITE);
    if (tick >= 80 && tick % 40 == 0) {
      TileAttunementAltar.AttunementConstellationFinder finder =
          new TileAttunementAltar.AttunementConstellationFinder(altar.getLevel(), altar.getBlockPos());
      finder.getConstellationPositions(cst).forEach(pos -> {
        Vector3 from = VectorUtil.withRandomOffset(Vector3.atBottomCenter(altar), HEXA_RAND, 0.1F);
        EffectHelper.of(EffectTemplatesAS.LIGHT_BEAM)
            .spawn(from)
            .setup(from.copy().addY(6), 1.2, 1.2)
            .color(beamColor)
            .setAlpha(0.8F)
            .setMaxAge(55);
      });
    }

    double scale = 7.0D;
    double edgeScale = (scale * 2 + 1);
    for (int i = 0; i < 7; i++) {
      Vector3 offset = new Vector3(altar).add(-scale, 0.1, -scale);
      if (HEXA_RAND.nextBoolean()) {
        offset.add(edgeScale * (HEXA_RAND.nextBoolean() ? 1 : 0), 0, HEXA_RAND.nextFloat() * edgeScale);
      } else {
        offset.add(HEXA_RAND.nextFloat() * edgeScale, 0, edgeScale * (HEXA_RAND.nextBoolean() ? 1 : 0));
      }

      EntityVisualFX fx = EffectHelper.of(EffectTemplatesAS.GENERIC_PARTICLE)
          .spawn(offset)
          .alpha(FXAlphaFunction.FADE_OUT)
          .color(FXColorFunction.WHITE)
          .setScale(0.3F + HEXA_RAND.nextFloat() * 0.15F)
          .setGravity(Vector3.y(0.0002F + HEXA_RAND.nextFloat() * 0.0001F))
          .setMaxAge(40 + HEXA_RAND.nextInt(10));

      if (HEXA_RAND.nextBoolean()) {
        fx.color(FXColorFunction.constant(cst.getConstellationColor()));
      }
    }

    if (tick >= 200) {
      for (int i = 0; i < 3; i++) {
        Vector3 at = Vector3.atBottomCenter(altar);
        at.addX(HEXA_RAND.nextFloat() * 7F * (HEXA_RAND.nextBoolean() ? 1 : -1));
        at.addZ(HEXA_RAND.nextFloat() * 7F * (HEXA_RAND.nextBoolean() ? 1 : -1));

        EntityVisualFX fx = EffectHelper.of(EffectTemplatesAS.GENERIC_PARTICLE)
            .spawn(at)
            .setAlpha(0.75F)
            .alpha(FXAlphaFunction.FADE_OUT)
            .color(FXColorFunction.WHITE)
            .setScale(0.3F + HEXA_RAND.nextFloat() * 0.1F)
            .setGravity(Vector3.y(0.001F + HEXA_RAND.nextFloat() * 0.0005F))
            .setMaxAge(20 + HEXA_RAND.nextInt(10));

        if (HEXA_RAND.nextBoolean()) {
          fx.color(FXColorFunction.constant(cst.getConstellationColor()));
        }
        if (tick >= 400) {
          fx.setScale(0.4F + HEXA_RAND.nextFloat() * 0.2F);
        }
      }
    }

    if (tick >= 460 && tick % 5 == 0) {
      Vector3 from = VectorUtil.withRandomOffset(Vector3.atBottomCenter(altar), HEXA_RAND, 0.25F);
      EffectHelper.of(EffectTemplatesAS.LIGHT_BEAM)
          .spawn(from)
          .setup(from.copy().addY(8), 2.4, 1.8)
          .setAlpha(0.8F)
          .setMaxAge(30 + HEXA_RAND.nextInt(15));
    }

    if (tick >= 490) {
      for (int i = 0; i < 25; i++) {
        Vector3 at = Vector3.atBottomCenter(altar).addY(HEXA_RAND.nextFloat());
        EntityVisualFX fx = EffectHelper.of(EffectTemplatesAS.GENERIC_PARTICLE)
            .spawn(at)
            .color(FXColorFunction.WHITE)
            .alpha(FXAlphaFunction.FADE_OUT)
            .setAlpha(0.75F)
            .setScale(0.25F + HEXA_RAND.nextFloat() * 0.15F)
            .setMotion(Vector3.random(HEXA_RAND).setY(0).normalize().multiply(0.025F + HEXA_RAND.nextFloat() * 0.075F))
            .setMaxAge(60 + HEXA_RAND.nextInt(40));

        if (HEXA_RAND.nextBoolean()) {
          fx.color(FXColorFunction.constant(cst.getConstellationColor()));
        }
      }
    }

    ci.cancel();
  }
}
