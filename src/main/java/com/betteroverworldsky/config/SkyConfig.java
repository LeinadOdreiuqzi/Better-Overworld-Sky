package com.betteroverworldsky.config;

import com.betteroverworldsky.BetterOverworldSkyClient;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class SkyConfig {
	private static final Gson GSON = new GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create();

	private static final Path CONFIG_PATH = FabricLoader.getInstance()
		.getConfigDir()
		.resolve("better_overworld_sky.json");

	private static SkyConfig instance = new SkyConfig();
	private static long configVersion = 1L;

	// Master toggle
	public boolean enabled = true;

	// Multi-layer stars & parallax
	public boolean enableCustomStars = true;
	public long starSeed = 10842L;
	public int starCount = 3600;
	public float starMinSize = 0.06f;
	public float starMaxSize = 0.25f;
	public float starBrightnessMultiplier = 1.35f;
	public float starParallaxStrength = 1.0f;
	public boolean enableStarColors = true;
	public float starColorSaturation = 0.78f;
	public boolean enableTwinkle = true;
	public float twinkleSpeed = 0.55f;
	public float twinkleAmplitude = 0.36f;

	// North Star (Polaris - Vanilla+ pixel art)
	public boolean enableNorthStar = true;
	public float northStarSize = 0.44f;
	public float northStarElevationDegrees = 28.0f;

	// Naked-eye Planets & Astronomical Calendar (synced to MC clock)
	public boolean enablePlanets = true;
	public double astronomicalYearDays = 48.0;
	public float planetBrightness = 1.15f;
	public float planetSizeScale = 1.0f;

	// Realistic Pixel-Art Milky Way (with Great Rift & Galactic Core)
	public boolean enableMilkyWay = true;
	public float milkyWayOpacity = 0.72f;
	public float milkyWayTiltDegrees = 58.0f;
	public int milkyWayDustStars = 2200;

	// Soft Lunar Halo
	public boolean enableLunarHalo = true;
	public float lunarHaloOpacity = 0.34f;
	public float lunarHaloScale = 1.35f;

	// Occasional Shooting Stars
	public boolean enableShootingStars = true;
	public float shootingStarFrequency = 1.0f;
	public int maxSimultaneousShootingStars = 3;

	// Cold-Biome Auroras
	public boolean enableAuroras = true;
	public float auroraOpacity = 0.34f;
	public float auroraColdTemperatureThreshold = 0.15f;

	// Biome & Altitude Sky Profiles
	public boolean enableBiomeSkyProfiles = true;
	public float biomeTransitionSpeed = 0.35f;
	public boolean enableAltitudeClarity = true;
	public boolean enableColdMoonIceRing = true;

	public static SkyConfig get() {
		return instance;
	}

	public static long getVersion() {
		return configVersion;
	}

	public static Path getConfigPath() {
		return CONFIG_PATH;
	}

	public static void load() {
		if (Files.exists(CONFIG_PATH)) {
			try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
				SkyConfig loaded = GSON.fromJson(reader, SkyConfig.class);
				if (loaded != null) {
					loaded.sanitize();
					instance = loaded;
				}
			} catch (Exception e) {
				BetterOverworldSkyClient.LOGGER.error("Failed to read Better Overworld Sky config at {}, using defaults", CONFIG_PATH, e);
				instance = new SkyConfig();
			}
		} else {
			instance = new SkyConfig();
		}
		instance.sanitize();
		save();
		configVersion++;
	}

	public static void save() {
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
				GSON.toJson(instance, writer);
			}
		} catch (IOException e) {
			BetterOverworldSkyClient.LOGGER.error("Failed to write Better Overworld Sky config at {}", CONFIG_PATH, e);
		}
	}

	public static void markDirty() {
		instance.sanitize();
		save();
		configVersion++;
	}

	public void sanitize() {
		starCount = clampInt(starCount, 200, 10000);
		starMinSize = clampFloat(starMinSize, 0.03f, 0.6f);
		starMaxSize = clampFloat(starMaxSize, starMinSize, 0.9f);
		starBrightnessMultiplier = clampFloat(starBrightnessMultiplier, 0.1f, 3.0f);
		starParallaxStrength = clampFloat(starParallaxStrength, 0.0f, 3.0f);
		starColorSaturation = clampFloat(starColorSaturation, 0.0f, 1.5f);
		twinkleSpeed = clampFloat(twinkleSpeed, 0.1f, 6.0f);
		twinkleAmplitude = clampFloat(twinkleAmplitude, 0.0f, 0.75f);

		northStarSize = clampFloat(northStarSize, 0.15f, 1.2f);
		northStarElevationDegrees = clampFloat(northStarElevationDegrees, 5.0f, 80.0f);

		astronomicalYearDays = clampDouble(astronomicalYearDays, 8.0, 365.0);
		planetBrightness = clampFloat(planetBrightness, 0.2f, 2.5f);
		planetSizeScale = clampFloat(planetSizeScale, 0.5f, 2.5f);

		milkyWayOpacity = clampFloat(milkyWayOpacity, 0.0f, 1.0f);
		milkyWayTiltDegrees = clampFloat(milkyWayTiltDegrees, 0.0f, 180.0f);
		milkyWayDustStars = clampInt(milkyWayDustStars, 0, 5000);

		lunarHaloOpacity = clampFloat(lunarHaloOpacity, 0.0f, 1.0f);
		lunarHaloScale = clampFloat(lunarHaloScale, 0.8f, 3.5f);

		shootingStarFrequency = clampFloat(shootingStarFrequency, 0.1f, 5.0f);
		maxSimultaneousShootingStars = clampInt(maxSimultaneousShootingStars, 1, 8);

		auroraOpacity = clampFloat(auroraOpacity, 0.0f, 1.0f);
		auroraColdTemperatureThreshold = clampFloat(auroraColdTemperatureThreshold, -0.5f, 1.0f);

		biomeTransitionSpeed = clampFloat(biomeTransitionSpeed, 0.05f, 3.0f);
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static float clampFloat(float value, float min, float max) {
		if (Float.isNaN(value) || Float.isInfinite(value)) {
			return min;
		}
		return Math.max(min, Math.min(max, value));
	}

	private static double clampDouble(double value, double min, double max) {
		if (Double.isNaN(value) || Double.isInfinite(value)) {
			return min;
		}
		return Math.max(min, Math.min(max, value));
	}
}
