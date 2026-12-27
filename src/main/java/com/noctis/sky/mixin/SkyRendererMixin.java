package com.noctis.sky.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.noctis.sky.config.NoctisConfig;
import com.noctis.sky.render.NoctisSkyRenderer;
import com.noctis.sky.render.PlanetSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.MoonPhase;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin {
	@Unique
	private NoctisSkyRenderer noctis$renderer;

	@Unique
	private NoctisSkyRenderer noctis$getOrCreateRenderer() {
		if (this.noctis$renderer == null) {
			this.noctis$renderer = new NoctisSkyRenderer();
		}
		return this.noctis$renderer;
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void noctis$extractEnvironmentState(
		ClientLevel level,
		float partialTick,
		Camera camera,
		SkyRenderState renderState,
		CallbackInfo ci
	) {
		if (renderState.skybox != DimensionType.Skybox.OVERWORLD) {
			return;
		}
		double timeSeconds = (level.getGameTime() + partialTick) * 0.05;
		double mcDays = PlanetSystem.getWorldDays(level, partialTick);
		BlockPos pos = camera.blockPosition();
		Biome biome = level.getBiome(pos).value();
		NoctisConfig config = NoctisConfig.get();
		boolean coldBiome = biome.getBaseTemperature() <= config.auroraColdTemperatureThreshold
			|| biome.coldEnoughToSnow(pos, level.getSeaLevel());
		noctis$getOrCreateRenderer().updateEnvironmentState(
			timeSeconds,
			mcDays,
			renderState.sunAngle,
			renderState.rainBrightness,
			coldBiome,
			camera.yRot(),
			camera.xRot()
		);
	}

	@Inject(method = "renderMoon", at = @At("HEAD"))
	private void noctis$renderLunarHalo(
		RenderPass renderPass,
		MoonPhase moonPhase,
		float rainBrightness,
		PoseStack poseStack,
		CallbackInfo ci
	) {
		noctis$getOrCreateRenderer().renderLunarHalo(renderPass, moonPhase, rainBrightness, poseStack);
	}

	@Inject(method = "renderStars", at = @At("HEAD"), cancellable = true)
	private void noctis$renderEnhancedNightSky(
		RenderPass renderPass,
		float starBrightness,
		PoseStack poseStack,
		CallbackInfo ci
	) {
		if (noctis$getOrCreateRenderer().renderNightSky(renderPass, starBrightness, poseStack)) {
			ci.cancel();
		}
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void noctis$closeRenderer(CallbackInfo ci) {
		if (this.noctis$renderer != null) {
			this.noctis$renderer.close();
			this.noctis$renderer = null;
		}
	}
}
