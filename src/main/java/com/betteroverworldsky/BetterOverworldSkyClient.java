package com.betteroverworldsky;

import com.betteroverworldsky.config.SkyConfig;
import com.betteroverworldsky.render.BiomeSkyProfile;
import com.betteroverworldsky.render.PlanetSystem;
import com.betteroverworldsky.render.SkyPipelines;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public final class BetterOverworldSkyClient implements ClientModInitializer {
	public static final String MOD_ID = "better_overworld_sky";
	public static final Logger LOGGER = LoggerFactory.getLogger("BetterOverworldSky");

	@Override
	public void onInitializeClient() {
		SkyConfig.load();
		SkyPipelines.register();
		registerCommands();
		LOGGER.info("Better Overworld Sky initialized (config: {})", SkyConfig.getConfigPath());
	}

	private static void registerCommands() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(buildCommandTree("bos"));
			dispatcher.register(buildCommandTree("betteroverworldsky"));
		});
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> buildCommandTree(String rootName) {
		return ClientCommands.literal(rootName)
			.then(ClientCommands.literal("reload").executes(ctx -> {
				SkyConfig.load();
				ctx.getSource().sendFeedback(Component.literal("[Better Overworld Sky] Configuration reloaded and sky buffers scheduled for rebuild."));
				return 1;
			}))
			.then(ClientCommands.literal("toggle").executes(ctx -> {
				SkyConfig cfg = SkyConfig.get();
				cfg.enabled = !cfg.enabled;
				SkyConfig.markDirty();
				ctx.getSource().sendFeedback(Component.literal("[Better Overworld Sky] Night sky enhancements " + (cfg.enabled ? "enabled" : "disabled") + "."));
				return 1;
			}))
			.then(ClientCommands.literal("status").executes(ctx -> {
				SkyConfig cfg = SkyConfig.get();
				ctx.getSource().sendFeedback(Component.literal(
					"[Better Overworld Sky] Enabled=" + cfg.enabled
						+ " | Stars=" + cfg.starCount
						+ " | Planets=" + cfg.enablePlanets
						+ " | MilkyWay=" + cfg.enableMilkyWay
						+ " | ShootingStars=" + cfg.enableShootingStars
						+ " | LunarHalo=" + cfg.enableLunarHalo
						+ " | NorthStar=" + cfg.enableNorthStar
						+ " | Auroras=" + cfg.enableAuroras
						+ " | BiomeProfiles=" + cfg.enableBiomeSkyProfiles
				));
				return 1;
			}))
			.then(ClientCommands.literal("sky").executes(ctx -> {
				Minecraft mc = Minecraft.getInstance();
				if (mc.level == null) {
					ctx.getSource().sendFeedback(Component.literal("[Better Overworld Sky] Not in a world."));
					return 0;
				}
				double mcDays = PlanetSystem.getWorldDays(mc.level, 0.0f);
				SkyConfig cfg = SkyConfig.get();
				double yearDays = cfg.astronomicalYearDays;
				int year = (int) (mcDays / yearDays) + 1;
				int dayOfYear = (int) (mcDays % yearDays) + 1;

				ctx.getSource().sendFeedback(Component.literal(
					"[Better Overworld Sky] Calendar: Year " + year + ", Day " + dayOfYear + "/" + (int) Math.round(yearDays)
				));

				if (mc.player != null) {
					BlockPos pos = mc.player.blockPosition();
					BiomeSkyProfile.Category category = BiomeSkyProfile.classify(mc.level.getBiome(pos), pos, mc.level.getSeaLevel(), cfg);
					float altBonus = BiomeSkyProfile.computeAltitudeFactor(mc.player.getY(), cfg);
					ctx.getSource().sendFeedback(Component.literal(String.format(
						" Biome Profile: %s | Altitude Clarity: %.0f%% (Y=%d)",
						category.displayName,
						altBonus * 100.0f,
						pos.getY()
					)));
				}

				List<PlanetSystem.PlanetEphemeris> list = PlanetSystem.computeAllEphemerides(mcDays, yearDays);
				for (PlanetSystem.PlanetEphemeris eph : list) {
					String line = String.format(
						" - %s: %s (elongation %.0f°, brightness %.0f%%)",
						eph.planet().displayName,
						eph.phaseLabel(),
						eph.elongationDegrees(),
						eph.brightness() * 100.0f
					);
					ctx.getSource().sendFeedback(Component.literal(line));
				}
				return 1;
			}));
	}
}
