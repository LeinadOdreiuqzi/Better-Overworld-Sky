package com.noctis.sky.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.noctis.sky.config.NoctisConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.clock.ClockInstance;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight heliocentric astronomical calendar & naked-eye planet renderer.
 *
 * Syncs with Minecraft's continuous dayTime (1 astronomical year = 96 MC days = 12 lunar cycles).
 * Computes real geocentric ecliptic elongation & apparent brightness for Mercury, Venus, Mars,
 * Jupiter, and Saturn — rendering each as a crisp Vanilla+ pixel-art star that shines steadily
 * (planets barely twinkle compared to stars, just like in the real night sky).
 */
public final class PlanetSystem implements AutoCloseable {
	public static final double MC_YEAR_DAYS = 96.0; // 12 full 8-day Minecraft lunar cycles
	private static final float PLANET_RADIUS = 94.0f;

	public enum Planet {
		// name, semiMajorAxis (AU), orbitalPeriod (Earth years), initialPhaseRad, inclinationDeg, baseSize, RGB
		MERCURY("Mercury", 0.387, 0.2408, 0.8, 3.5f, 0.24f, 0.88f, 0.86f, 0.90f),
		VENUS("Venus", 0.723, 0.6152, 2.3, 2.2f, 0.42f, 1.00f, 0.97f, 0.88f),
		MARS("Mars", 1.524, 1.8808, 4.1, 1.8f, 0.34f, 1.00f, 0.56f, 0.36f),
		JUPITER("Jupiter", 5.203, 11.862, 1.2, 1.3f, 0.40f, 0.99f, 0.93f, 0.78f),
		SATURN("Saturn", 9.537, 29.457, 5.0, 2.4f, 0.32f, 0.95f, 0.85f, 0.62f);

		public final String displayName;
		public final double orbitAu;
		public final double periodYears;
		public final double epochPhaseRad;
		public final float eclipticInclinationDeg;
		public final float baseSize;
		public final float r;
		public final float g;
		public final float b;

		Planet(
			String displayName,
			double orbitAu,
			double periodYears,
			double epochPhaseRad,
			float eclipticInclinationDeg,
			float baseSize,
			float r,
			float g,
			float b
		) {
			this.displayName = displayName;
			this.orbitAu = orbitAu;
			this.periodYears = periodYears;
			this.epochPhaseRad = epochPhaseRad;
			this.eclipticInclinationDeg = eclipticInclinationDeg;
			this.baseSize = baseSize;
			this.r = r;
			this.g = g;
			this.b = b;
		}
	}

	public record PlanetEphemeris(
		Planet planet,
		float elongationRad,     // angle offset from the Sun along the ecliptic (-PI..PI)
		float latitudeRad,       // small offset perpendicular to ecliptic
		float brightness,        // apparent brightness 0.35..1.35 (brightest near opposition / max elongation)
		boolean visibleAtNight   // true if sufficiently far from the Sun's glare
	) {
		public float elongationDegrees() {
			return elongationRad * Mth.RAD_TO_DEG;
		}

		public String phaseLabel() {
			float deg = Math.abs(elongationDegrees());
			if (deg < 14.0f) {
				return "Near Sun (glare)";
			}
			if (deg > 145.0f) {
				return "Opposition (peak brightness)";
			}
			return elongationRad > 0 ? "Evening sky (West)" : "Morning sky (East)";
		}
	}

	private final GpuBuffer pixelStarBuffer;
	private final int pixelStarIndexCount;

	public PlanetSystem() {
		// Pre-bake a single crisp Vanilla+ pixel-art 5x5 star pattern on the XZ plane (at y=0)
		// Each planet transforms this static mesh onto the ecliptic with its own size and spectral tint.
		int quadCount = 9; // center + 4 inner cross pixels + 4 outer faint cross tips
		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(
			quadCount * 4 * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

			float px = 1.0f;
			int core = ARGB.color(255, 255, 255, 255);
			int innerCross = ARGB.color(195, 248, 248, 255);
			int outerCross = ARGB.color(82, 235, 240, 255);

			// Center bright pixel (1x1)
			emitUnitPixel(builder, 0.0f, 0.0f, px * 0.55f, core);

			// 4 inner cardinal pixels (forms crisp pixel "+" shape)
			emitUnitPixel(builder, px * 1.0f, 0.0f, px * 0.45f, innerCross);
			emitUnitPixel(builder, -px * 1.0f, 0.0f, px * 0.45f, innerCross);
			emitUnitPixel(builder, 0.0f, px * 1.0f, px * 0.45f, innerCross);
			emitUnitPixel(builder, 0.0f, -px * 1.0f, px * 0.45f, innerCross);

			// 4 subtle outer tips (gives recognizable planetary brilliance without HD blur)
			emitUnitPixel(builder, px * 2.0f, 0.0f, px * 0.38f, outerCross);
			emitUnitPixel(builder, -px * 2.0f, 0.0f, px * 0.38f, outerCross);
			emitUnitPixel(builder, 0.0f, px * 2.0f, px * 0.38f, outerCross);
			emitUnitPixel(builder, 0.0f, -px * 2.0f, px * 0.38f, outerCross);

			try (MeshData mesh = builder.buildOrThrow()) {
				this.pixelStarIndexCount = mesh.drawState().indexCount();
				this.pixelStarBuffer = RenderSystem.getDevice().createBuffer(
					() -> "Noctis pixel planet star",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
					mesh.vertexBuffer()
				);
			}
		}
	}

	private static void emitUnitPixel(BufferBuilder builder, float cx, float cz, float half, int argb) {
		builder.addVertex(cx - half, 0.0f, cz - half).setColor(argb);
		builder.addVertex(cx + half, 0.0f, cz - half).setColor(argb);
		builder.addVertex(cx + half, 0.0f, cz + half).setColor(argb);
		builder.addVertex(cx - half, 0.0f, cz + half).setColor(argb);
	}

	public static double getWorldDays(ClientLevel level, float partialTick) {
		return level.dimensionType().defaultClock()
			.map(clock -> {
				ClockInstance inst = level.clockManager().getInstance(clock);
				return (inst.totalTicks() + inst.partialTick()) / 24000.0;
			})
			.orElse((level.getGameTime() + partialTick) / 24000.0);
	}

	/**
	 * Computes the current geocentric ecliptic position and apparent brightness of a planet
	 * from Minecraft's continuous world dayTime.
	 */
	public static PlanetEphemeris computeEphemeris(Planet planet, double mcDays) {
		double years = mcDays / MC_YEAR_DAYS;
		double earthAngle = years * Mth.TWO_PI;
		double planetAngle = planet.epochPhaseRad + (years / planet.periodYears) * Mth.TWO_PI;

		// Heliocentric 2D coordinates (Earth at 1 AU)
		double ex = Math.cos(earthAngle);
		double ey = Math.sin(earthAngle);
		double px = planet.orbitAu * Math.cos(planetAngle);
		double py = planet.orbitAu * Math.sin(planetAngle);

		// Vector from Earth to Planet, and Earth to Sun (-ex, -ey)
		double dx = px - ex;
		double dy = py - ey;
		double distAu = Math.sqrt(dx * dx + dy * dy);

		double geoPlanetLon = Math.atan2(dy, dx);
		double geoSunLon = Math.atan2(-ey, -ex);

		// Signed elongation from the Sun in [-PI, PI]
		double diff = geoPlanetLon - geoSunLon;
		while (diff > Math.PI) diff -= Math.PI * 2.0;
		while (diff < -Math.PI) diff += Math.PI * 2.0;

		float elongation = (float) diff;
		float lat = (float) (Math.sin(planetAngle) * planet.eclipticInclinationDeg * Mth.DEG_TO_RAD);

		// Distance-normalized brightness: closer to Earth = brighter
		double minDist = Math.abs(planet.orbitAu - 1.0);
		double maxDist = planet.orbitAu + 1.0;
		float closeness = (float) Mth.clamp((maxDist - distAu) / Math.max(0.1, maxDist - minDist), 0.0, 1.0);
		float brightness = 0.65f + 0.55f * closeness;

		// Venus is always very bright when outside solar glare; Mercury is subtler
		if (planet == Planet.VENUS) {
			brightness *= 1.25f;
		} else if (planet == Planet.MERCURY) {
			brightness *= 0.80f;
		}

		boolean visible = Math.abs(elongation) > (12.0f * Mth.DEG_TO_RAD);
		return new PlanetEphemeris(planet, elongation, lat, brightness, visible);
	}

	public static List<PlanetEphemeris> computeAllEphemerides(double mcDays) {
		List<PlanetEphemeris> list = new ArrayList<>(Planet.values().length);
		for (Planet p : Planet.values()) {
			list.add(computeEphemeris(p, mcDays));
		}
		return list;
	}

	/**
	 * Renders all visible naked-eye planets along Minecraft's ecliptic plane (relative to sunAngle).
	 */
	public void render(
		RenderPass renderPass,
		RenderSystem.AutoStorageIndexBuffer quadIndices,
		float sunAngleRad,
		float nightFactor,
		float rainBrightness,
		double mcDays,
		NoctisConfig config
	) {
		if (!config.enablePlanets || nightFactor <= 0.04f || rainBrightness <= 0.05f) {
			return;
		}

		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		GpuBuffer indexBuffer = quadIndices.getBuffer(pixelStarIndexCount);

		renderPass.pushDebugGroup(() -> "Noctis planets");
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(NoctisPipelines.SKY_ADDITIVE_QUADS));
		RenderSystem.bindDefaultUniforms(renderPass);
		renderPass.setVertexBuffer(0, pixelStarBuffer.slice());
		renderPass.setIndexBuffer(indexBuffer, quadIndices.type());

		PoseStack poseStack = new PoseStack();

		for (Planet planet : Planet.values()) {
			PlanetEphemeris eph = computeEphemeris(planet, mcDays);
			if (!eph.visibleAtNight()) {
				continue;
			}

			// Fade out smoothly if very close to the Sun's glare
			float glareFade = Mth.clamp((Math.abs(eph.elongationRad()) - 0.18f) / 0.25f, 0.0f, 1.0f);
			// Venus & Jupiter appear slightly earlier in twilight than regular stars
			float twilightBoost = (planet == Planet.VENUS || planet == Planet.JUPITER)
				? Mth.clamp(nightFactor * 1.45f, 0.0f, 1.0f)
				: nightFactor;

			float alpha = Mth.clamp(twilightBoost * rainBrightness * glareFade * eph.brightness * config.planetBrightness, 0.0f, 1.5f);
			if (alpha <= 0.01f) {
				continue;
			}

			// Place planet along Minecraft's exact ecliptic: YP(-90) + XP(sunAngle + elongation) + ZP(inclination)
			poseStack.pushPose();
			poseStack.rotateDegrees(Axis.YP, -90.0f);
			poseStack.rotate(Axis.XP, sunAngleRad + eph.elongationRad());
			poseStack.rotate(Axis.ZP, eph.latitudeRad());

			mvStack.pushMatrix();
			mvStack.mul(poseStack.last().pose());
			mvStack.translate(0.0f, PLANET_RADIUS, 0.0f);
			float size = planet.baseSize * config.planetSizeScale;
			mvStack.scale(size, 1.0f, size);

			GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(
				new Matrix4f(mvStack),
				new Vector4f(planet.r * alpha, planet.g * alpha, planet.b * alpha, alpha)
			);
			renderPass.setUniform("DynamicTransforms", dynamicSlice);
			renderPass.drawIndexed(pixelStarIndexCount, 1, 0, 0, 0);

			mvStack.popMatrix();
			poseStack.popPose();
		}

		renderPass.popDebugGroup();
	}

	@Override
	public void close() {
		pixelStarBuffer.close();
	}
}
