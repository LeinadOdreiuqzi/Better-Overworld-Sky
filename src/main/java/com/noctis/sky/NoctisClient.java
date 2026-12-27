package com.noctis.sky;

import com.noctis.sky.config.NoctisConfig;
import com.noctis.sky.render.NoctisPipelines;
import com.noctis.sky.render.PlanetSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public final class NoctisClient implements ClientModInitializer {
	public static final String MOD_ID = "noctis";
	public static final Logger LOGGER = LoggerFactory.getLogger("Noctis");

	@Override
	public void onInitializeClient() {
		NoctisConfig.load();
		NoctisPipelines.register();
		registerCommands();
		LOGGER.info("Noctis night sky renderer initialized (config: {})", NoctisConfig.getConfigPath());
	}

	private static void registerCommands() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
			dispatcher.register(ClientCommands.literal("noctis")
				.then(ClientCommands.literal("reload").executes(ctx -> {
					NoctisConfig.load();
					ctx.getSource().sendFeedback(Component.literal("[Noctis] Configuration reloaded and sky buffers scheduled for rebuild."));
					return 1;
				}))
				.then(ClientCommands.literal("toggle").executes(ctx -> {
					NoctisConfig cfg = NoctisConfig.get();
					cfg.enabled = !cfg.enabled;
					NoctisConfig.markDirty();
					ctx.getSource().sendFeedback(Component.literal("[Noctis] Night sky enhancements " + (cfg.enabled ? "enabled" : "disabled") + "."));
					return 1;
				}))
				.then(ClientCommands.literal("status").executes(ctx -> {
					NoctisConfig cfg = NoctisConfig.get();
					ctx.getSource().sendFeedback(Component.literal(
						"[Noctis] Enabled=" + cfg.enabled
							+ " | Stars=" + cfg.starCount
							+ " | Planets=" + cfg.enablePlanets
							+ " | MilkyWay=" + cfg.enableMilkyWay
							+ " | ShootingStars=" + cfg.enableShootingStars
							+ " | LunarHalo=" + cfg.enableLunarHalo
							+ " | NorthStar=" + cfg.enableNorthStar
							+ " | Auroras=" + cfg.enableAuroras
					));
					return 1;
				}))
				.then(ClientCommands.literal("sky").executes(ctx -> {
					Minecraft mc = Minecraft.getInstance();
					if (mc.level == null) {
						ctx.getSource().sendFeedback(Component.literal("[Noctis] Not in a world."));
						return 0;
					}
					double mcDays = PlanetSystem.getWorldDays(mc.level, 0.0f);
					int year = (int) (mcDays / PlanetSystem.MC_YEAR_DAYS) + 1;
					int dayOfYear = (int) (mcDays % PlanetSystem.MC_YEAR_DAYS) + 1;

					ctx.getSource().sendFeedback(Component.literal(
						"[Noctis Calendar] Year " + year + ", Day " + dayOfYear + "/" + (int) PlanetSystem.MC_YEAR_DAYS
					));

					List<PlanetSystem.PlanetEphemeris> list = PlanetSystem.computeAllEphemerides(mcDays);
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
				}))
			)
		);
	}
}
