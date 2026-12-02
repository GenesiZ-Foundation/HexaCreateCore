package com.genesiz.hexacreatecore.threedified.shaders.hooks;

import com.genesiz.hexacreatecore.threedified.RawGeometry;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.CompositeDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.dictionaries.ShaderDictionary;
import com.genesiz.hexacreatecore.threedified.shaders.renderers.LumenBasinLiquidRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

public final class LumenBasinShaderHook {

  private final ShaderDictionary dictionary;
  private float minXZ = 0.3125f;
  private float maxXZ = 0.6875f;
  private float yBot = 0.375f;
  private float yTop = 0.8125f;
  private float seedX = 0.0f;
  private float seedZ = 0.0f;
  private int lodGrid = 4;
  private boolean drawTop = true;

  private LumenBasinShaderHook(ShaderDictionary dictionary) {
    this.dictionary = dictionary;
  }

  public static LumenBasinShaderHook bind(ShaderDictionary... dictionaries) {
    ShaderDictionary active = (dictionaries.length == 1) ? dictionaries[0] : new CompositeDictionary(dictionaries);
    return new LumenBasinShaderHook(active);
  }

  public LumenBasinShaderHook bounds(float minXZ, float maxXZ, float yBot, float yTop) {
    this.minXZ = minXZ;
    this.maxXZ = maxXZ;
    this.yBot = yBot;
    this.yTop = yTop;
    return this;
  }

  public LumenBasinShaderHook seed(float seedX, float seedZ) {
    this.seedX = seedX;
    this.seedZ = seedZ;
    return this;
  }

  public LumenBasinShaderHook lod(int grid, boolean drawTop) {
    this.lodGrid = grid;
    this.drawTop = drawTop;
    return this;
  }

  public void render(PoseStack poseStack, MultiBufferSource bufferSource, float timeSeconds) {
    LumenBasinLiquidRenderer.render(
      bufferSource.getBuffer(RawGeometry.AMBIANCE_WATER),
      poseStack.last().pose(),
      minXZ, maxXZ, yBot, yTop,
      seedX, seedZ, timeSeconds, dictionary,
      lodGrid, drawTop
    );
  }
}
