package com.betteroverworldsky.mixin;

import com.betteroverworldsky.config.SkyConfig;
import com.betteroverworldsky.render.BiomeSkyProfile;
import com.betteroverworldsky.render.EnhancedSkyRenderer;
import com.betteroverworldsky.render.PlanetSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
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
	private EnhancedSkyRenderer bos$renderer;

	@Unique
	private int bos$lastBiomeX = Integer.MIN_VALUE;

	@Unique
	private int bos$lastBiomeY = Integer.MIN_VALUE;

	@Unique
	private int bos$lastBiomeZ = Integer.MIN_VALUE;

	@Unique
	private long bos$lastBiomeConfigVersion = -1L;

	@Unique
	private BiomeSkyProfile.Category bos$cachedCategory = BiomeSkyProfile.Category.STANDARD;

	@Unique
	private EnhancedSkyRenderer bos$getOrCreateRenderer() {
		if (this.bos$renderer == null) {
			this.bos$renderer = new EnhancedSkyRenderer();
		}
		return this.bos$renderer;
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void bos$extractEnvironmentState(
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
		SkyConfig config = SkyConfig.get();
		long cfgVer = SkyConfig.getVersion();

		// Cache 3D biome lookup until camera moves >= 2 blocks or config changes
		int dx = pos.getX() - this.bos$lastBiomeX;
		int dy = pos.getY() - this.bos$lastBiomeY;
		int dz = pos.getZ() - this.bos$lastBiomeZ;
		if (cfgVer != this.bos$lastBiomeConfigVersion
			|| this.bos$lastBiomeX == Integer.MIN_VALUE
			|| (dx * dx + dy * dy + dz * dz) >= 4
		) {
			Holder<Biome> biomeHolder = level.getBiome(pos);
			this.bos$cachedCategory = BiomeSkyProfile.classify(biomeHolder, pos, level.getSeaLevel(), config);
			this.bos$lastBiomeX = pos.getX();
			this.bos$lastBiomeY = pos.getY();
			this.bos$lastBiomeZ = pos.getZ();
			this.bos$lastBiomeConfigVersion = cfgVer;
		}

		bos$getOrCreateRenderer().updateEnvironmentState(
			timeSeconds,
			mcDays,
			renderState.sunAngle,
			renderState.rainBrightness,
			this.bos$cachedCategory,
			camera.position().y,
			camera.yRot(),
			camera.xRot(),
			config
		);
	}

	@Inject(method = "renderMoon", at = @At("HEAD"))
	private void bos$renderLunarHalo(
		RenderPass renderPass,
		MoonPhase moonPhase,
		float rainBrightness,
		PoseStack poseStack,
		CallbackInfo ci
	) {
		bos$getOrCreateRenderer().renderLunarHalo(renderPass, moonPhase, rainBrightness, poseStack);
	}

	@Inject(method = "renderStars", at = @At("HEAD"), cancellable = true)
	private void bos$renderEnhancedNightSky(
		RenderPass renderPass,
		float starBrightness,
		PoseStack poseStack,
		CallbackInfo ci
	) {
		if (bos$getOrCreateRenderer().renderNightSky(renderPass, starBrightness, poseStack)) {
			ci.cancel();
		}
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void bos$closeRenderer(CallbackInfo ci) {
		if (this.bos$renderer != null) {
			this.bos$renderer.close();
			this.bos$renderer = null;
		}
	}
}
