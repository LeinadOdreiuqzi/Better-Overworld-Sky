package com.betteroverworldsky.render;

import com.betteroverworldsky.config.SkyConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/**
 * Classifies Overworld biomes (vanilla & modded via tags/temperature) into subtle Vanilla+ night sky
 * profiles and smoothly interpolates visual multipliers with zero GPU buffer rebuilds.
 */
public final class BiomeSkyProfile {
	public enum Category {
		STANDARD("Standard Overworld"),
		DESERT_ARID("Arid Desert / Badlands (Bortle 1)"),
		MOUNTAIN_HIGH("High Mountain"),
		COLD_SNOWY("Cold / Snowy"),
		EXTREME_FROZEN("Extreme Frozen"),
		OCEAN_COAST("Ocean / Coast"),
		SWAMP_HUMID("Swamp / Humid"),
		JUNGLE_TROPICAL("Tropical Jungle"),
		PALE_GARDEN("Pale Garden"),
		CHERRY_GROVE("Cherry Grove"),
		MUSHROOM_MYSTIC("Mushroom Fields");

		public final String displayName;

		Category(String displayName) {
			this.displayName = displayName;
		}
	}

	private record Preset(
		float starBrightness,
		float starR, float starG, float starB,
		float milkyWayMult,
		float mwR, float mwG, float mwB,
		float twinkleMult,
		float haloOpacityMult,
		float haloScaleMult,
		float haloR, float haloG, float haloB,
		float iceHaloFactor,
		float shootingStarFreqMult,
		float auroraIntensity,
		float auroraR, float auroraG, float auroraB
	) {
	}

	private static final Preset PRESET_STANDARD = new Preset(
		1.00f, 1.00f, 1.00f, 1.00f,
		1.00f, 1.00f, 1.00f, 1.00f,
		1.00f,
		1.00f, 1.00f, 1.00f, 1.00f, 1.00f,
		0.00f, 1.00f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_DESERT = new Preset(
		1.18f, 1.02f, 1.00f, 0.96f,
		1.35f, 1.05f, 1.01f, 0.94f,
		0.92f,
		0.82f, 0.86f, 1.04f, 1.00f, 0.92f,
		0.00f, 1.45f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_MOUNTAIN = new Preset(
		1.14f, 0.98f, 1.00f, 1.04f,
		1.18f, 0.98f, 1.00f, 1.05f,
		0.72f,
		0.90f, 0.92f, 0.96f, 0.99f, 1.04f,
		0.25f, 1.20f,
		0.20f, 0.92f, 1.00f, 1.04f
	);

	private static final Preset PRESET_COLD_SNOWY = new Preset(
		1.08f, 0.95f, 0.99f, 1.05f,
		1.06f, 0.94f, 0.99f, 1.08f,
		0.95f,
		1.08f, 1.08f, 0.90f, 0.98f, 1.08f,
		0.65f, 1.05f,
		0.95f, 0.94f, 1.05f, 0.96f
	);

	private static final Preset PRESET_EXTREME_FROZEN = new Preset(
		1.14f, 0.92f, 0.98f, 1.08f,
		1.12f, 0.92f, 0.98f, 1.12f,
		0.85f,
		1.14f, 1.14f, 0.88f, 0.98f, 1.12f,
		1.00f, 1.15f,
		1.25f, 0.98f, 0.96f, 1.18f
	);

	private static final Preset PRESET_OCEAN = new Preset(
		0.98f, 0.96f, 0.99f, 1.04f,
		0.96f, 0.94f, 0.99f, 1.08f,
		1.16f,
		1.15f, 1.18f, 0.88f, 0.97f, 1.10f,
		0.00f, 1.05f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_SWAMP = new Preset(
		0.78f, 0.92f, 1.00f, 0.95f,
		0.60f, 0.86f, 0.98f, 0.92f,
		1.12f,
		1.18f, 1.28f, 0.84f, 1.02f, 0.94f,
		0.00f, 0.70f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_JUNGLE = new Preset(
		0.92f, 1.03f, 1.00f, 0.94f,
		0.84f, 1.02f, 0.99f, 0.93f,
		1.20f,
		1.12f, 1.16f, 1.04f, 1.00f, 0.90f,
		0.00f, 0.90f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_PALE_GARDEN = new Preset(
		0.84f, 0.94f, 0.95f, 0.98f,
		0.45f, 0.88f, 0.90f, 0.95f,
		0.75f,
		1.15f, 1.22f, 0.92f, 0.94f, 0.98f,
		0.00f, 0.55f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_CHERRY_GROVE = new Preset(
		1.04f, 1.04f, 0.97f, 1.02f,
		1.10f, 1.12f, 0.96f, 1.08f,
		0.90f,
		1.06f, 1.08f, 1.08f, 0.96f, 1.04f,
		0.00f, 1.15f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private static final Preset PRESET_MUSHROOM = new Preset(
		1.10f, 1.02f, 0.96f, 1.08f,
		1.22f, 1.14f, 0.94f, 1.16f,
		1.05f,
		1.10f, 1.12f, 1.06f, 0.94f, 1.12f,
		0.00f, 1.20f,
		0.00f, 1.00f, 1.00f, 1.00f
	);

	private BiomeSkyProfile() {
	}

	public static Category classify(Holder<Biome> biomeHolder, BlockPos pos, int seaLevel, SkyConfig config) {
		if (!config.enableBiomeSkyProfiles || biomeHolder == null) {
			return Category.STANDARD;
		}

		// 1. Iconic specialty biomes
		if (biomeHolder.is(Biomes.PALE_GARDEN)) {
			return Category.PALE_GARDEN;
		}
		if (biomeHolder.is(Biomes.CHERRY_GROVE)) {
			return Category.CHERRY_GROVE;
		}
		if (biomeHolder.is(Biomes.MUSHROOM_FIELDS)) {
			return Category.MUSHROOM_MYSTIC;
		}
		if (biomeHolder.is(Biomes.SWAMP) || biomeHolder.is(Biomes.MANGROVE_SWAMP)) {
			return Category.SWAMP_HUMID;
		}
		if (biomeHolder.is(Biomes.ICE_SPIKES) || biomeHolder.is(Biomes.FROZEN_PEAKS)) {
			return Category.EXTREME_FROZEN;
		}

		// 2. Tag-based groups (also covers modded biomes like Terralith / Biomes O' Plenty)
		if (biomeHolder.is(Biomes.DESERT) || biomeHolder.is(BiomeTags.IS_BADLANDS) || biomeHolder.is(BiomeTags.IS_SAVANNA)) {
			return Category.DESERT_ARID;
		}
		if (biomeHolder.is(BiomeTags.IS_JUNGLE)) {
			return Category.JUNGLE_TROPICAL;
		}
		if (biomeHolder.is(BiomeTags.IS_OCEAN) || biomeHolder.is(BiomeTags.IS_DEEP_OCEAN) || biomeHolder.is(BiomeTags.IS_BEACH)) {
			Biome biome = biomeHolder.value();
			if (biome.getBaseTemperature() <= config.auroraColdTemperatureThreshold) {
				return Category.COLD_SNOWY;
			}
			return Category.OCEAN_COAST;
		}

		// 3. Temperature & snow / mountain fallback
		Biome biome = biomeHolder.value();
		float baseTemp = biome.getBaseTemperature();
		boolean coldSnowy = baseTemp <= config.auroraColdTemperatureThreshold
			|| biome.coldEnoughToSnow(pos, seaLevel);

		if (coldSnowy) {
			if (baseTemp <= -0.35f) {
				return Category.EXTREME_FROZEN;
			}
			return Category.COLD_SNOWY;
		}

		if (biomeHolder.is(BiomeTags.IS_MOUNTAIN)) {
			return Category.MOUNTAIN_HIGH;
		}

		if (!biome.hasPrecipitation() && baseTemp >= 1.2f) {
			return Category.DESERT_ARID;
		}

		return Category.STANDARD;
	}

	private static Preset presetFor(Category category) {
		return switch (category) {
			case DESERT_ARID -> PRESET_DESERT;
			case MOUNTAIN_HIGH -> PRESET_MOUNTAIN;
			case COLD_SNOWY -> PRESET_COLD_SNOWY;
			case EXTREME_FROZEN -> PRESET_EXTREME_FROZEN;
			case OCEAN_COAST -> PRESET_OCEAN;
			case SWAMP_HUMID -> PRESET_SWAMP;
			case JUNGLE_TROPICAL -> PRESET_JUNGLE;
			case PALE_GARDEN -> PRESET_PALE_GARDEN;
			case CHERRY_GROVE -> PRESET_CHERRY_GROVE;
			case MUSHROOM_MYSTIC -> PRESET_MUSHROOM;
			default -> PRESET_STANDARD;
		};
	}

	public static float computeAltitudeFactor(double cameraY, SkyConfig config) {
		if (!config.enableAltitudeClarity) {
			return 0.0f;
		}
		return Mth.clamp((float) ((cameraY - 110.0) / 120.0), 0.0f, 1.0f);
	}

	/**
	 * Mutable smoothly-interpolated state owned by EnhancedSkyRenderer (zero per-frame allocations).
	 */
	public static final class State {
		public Category currentCategory = Category.STANDARD;
		public float altitudeFactor = 0.0f;

		public float starBrightness = 1.0f;
		public float starR = 1.0f, starG = 1.0f, starB = 1.0f;

		public float milkyWayMult = 1.0f;
		public float mwR = 1.0f, mwG = 1.0f, mwB = 1.0f;

		public float twinkleMult = 1.0f;

		public float haloOpacityMult = 1.0f;
		public float haloScaleMult = 1.0f;
		public float haloR = 1.0f, haloG = 1.0f, haloB = 1.0f;

		public float iceHaloFactor = 0.0f;
		public float shootingStarFreqMult = 1.0f;

		public float auroraIntensity = 0.0f;
		public float auroraR = 1.0f, auroraG = 1.0f, auroraB = 1.0f;

		private double lastTimeSeconds = -1.0;

		public void update(Category category, double cameraY, double timeSeconds, SkyConfig config) {
			this.currentCategory = category;
			float targetAlt = computeAltitudeFactor(cameraY, config);
			Preset p = config.enableBiomeSkyProfiles ? presetFor(category) : PRESET_STANDARD;

			// Apply subtle observatory clarity bonus at high altitude (Y > 110)
			float targetStarBright = p.starBrightness * (1.0f + 0.20f * targetAlt);
			float targetMwMult = p.milkyWayMult * (1.0f + 0.25f * targetAlt);
			float targetTwinkle = p.twinkleMult * (1.0f - 0.35f * targetAlt);

			float dt;
			if (lastTimeSeconds < 0.0) {
				dt = 10.0f; // snap immediately on world join
			} else {
				dt = (float) Math.max(0.0, Math.min(0.25, timeSeconds - lastTimeSeconds));
			}
			lastTimeSeconds = timeSeconds;

			float blend = Math.min(1.0f, dt * config.biomeTransitionSpeed);
			if (blend >= 0.999f) {
				blend = 1.0f;
			}

			altitudeFactor = Mth.lerp(blend, altitudeFactor, targetAlt);
			starBrightness = Mth.lerp(blend, starBrightness, targetStarBright);
			starR = Mth.lerp(blend, starR, p.starR);
			starG = Mth.lerp(blend, starG, p.starG);
			starB = Mth.lerp(blend, starB, p.starB);

			milkyWayMult = Mth.lerp(blend, milkyWayMult, targetMwMult);
			mwR = Mth.lerp(blend, mwR, p.mwR);
			mwG = Mth.lerp(blend, mwG, p.mwG);
			mwB = Mth.lerp(blend, mwB, p.mwB);

			twinkleMult = Mth.lerp(blend, twinkleMult, targetTwinkle);

			haloOpacityMult = Mth.lerp(blend, haloOpacityMult, p.haloOpacityMult);
			haloScaleMult = Mth.lerp(blend, haloScaleMult, p.haloScaleMult);
			haloR = Mth.lerp(blend, haloR, p.haloR);
			haloG = Mth.lerp(blend, haloG, p.haloG);
			haloB = Mth.lerp(blend, haloB, p.haloB);

			iceHaloFactor = Mth.lerp(blend, iceHaloFactor, config.enableColdMoonIceRing ? p.iceHaloFactor : 0.0f);
			shootingStarFreqMult = Mth.lerp(blend, shootingStarFreqMult, p.shootingStarFreqMult);

			auroraIntensity = Mth.lerp(blend, auroraIntensity, p.auroraIntensity);
			auroraR = Mth.lerp(blend, auroraR, p.auroraR);
			auroraG = Mth.lerp(blend, auroraG, p.auroraG);
			auroraB = Mth.lerp(blend, auroraB, p.auroraB);
		}
	}
}
