package com.genesiz.hexacreatecore.mixins.compat;

import com.genesiz.hexacreatecore.compat.ExternalPerfConfigTuner;
import com.genesiz.hexacreatecore.threedified.ambiance.AmbianceClientSettings;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VideoSettingsScreen.class)
public abstract class VideoSettingsAmbianceMixin extends OptionsSubScreen {

  protected VideoSettingsAmbianceMixin(Screen lastScreen, Options options, Component title) {
    super(lastScreen, options, title);
  }

  @Inject(method = "addOptions", at = @At("TAIL"))
  private void hexacreatecore$addAmbianceOptions(CallbackInfo ci) {
    if (this.list != null) {
      this.list.addSmall(
        AmbianceClientSettings.createDistanceOption(),
        AmbianceClientSettings.createGodrayOption()
      );
      this.list.addSmall(
        AmbianceClientSettings.createLeafSwayOption(),
        AmbianceClientSettings.createLeafClusterOption()
      );
      this.list.addSmall(
        AmbianceClientSettings.createLeafCanopyDepthOption(),
        AmbianceClientSettings.createPlantSwayOption()
      );
      this.list.addSmall(
        AmbianceClientSettings.createMaxPlantsOption(),
        AmbianceClientSettings.createPlayerWakeOption()
      );
      this.list.addSmall(
        AmbianceClientSettings.createTideRadiusOption(),
        AmbianceClientSettings.createGrassWindOption()
      );
      this.list.addSmall(
        AmbianceClientSettings.createFootprintOption(),
        AmbianceClientSettings.createMaxParticlesOption()
      );
      this.list.addSmall(
        ExternalPerfConfigTuner.createAutoTuneOption(),
        ExternalPerfConfigTuner.createCosmicEntropyOption()
      );
      this.list.addSmall(
        ExternalPerfConfigTuner.createC2meThreadsOption(),
        ExternalPerfConfigTuner.createSableRangeOption()
      );
    }
  }
}
