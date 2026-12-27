package com.betteroverworldsky.render;

import com.betteroverworldsky.config.SkyConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.MoonPhase;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;

/**
 * High-performance Vanilla+ pixel-art night sky renderer for Minecraft 26.3 (RenderPearl).
 */
public final class EnhancedSkyRenderer implements AutoCloseable {
	private static final int DEPTH_LAYERS = 3;
	private static final int TWINKLE_BUCKETS = 8;

	private static final float[] LAYER_RADIUS = {118.0f, 98.0f, 80.0f};
	private static final float[] LAYER_PARALLAX = {-0.024f, 0.014f, 0.058f};

	private static final float MILKY_WAY_RADIUS = 114.0f;
	private static final float MILKY_WAY_PARALLAX = -0.024f;
	private static final float NORTH_STAR_RADIUS = 84.0f;

	private static final float[][] SPECTRAL_PALETTE = {
		{0.66f, 0.80f, 1.00f},
		{0.84f, 0.91f, 1.00f},
		{0.98f, 0.98f, 1.00f},
		{1.00f, 0.95f, 0.83f},
		{1.00f, 0.83f, 0.64f},
		{0.98f, 0.70f, 0.54f}
	};

	private static final float[] SPECTRAL_WEIGHTS = {0.15f, 0.24f, 0.29f, 0.16f, 0.11f, 0.05f};

	private static final float[] TWINKLE_F1 = new float[DEPTH_LAYERS * TWINKLE_BUCKETS];
	private static final float[] TWINKLE_F2 = new float[DEPTH_LAYERS * TWINKLE_BUCKETS];
	private static final float[] TWINKLE_F3 = new float[DEPTH_LAYERS * TWINKLE_BUCKETS];
	private static final float[] TWINKLE_P1 = new float[DEPTH_LAYERS * TWINKLE_BUCKETS];
	private static final float[] TWINKLE_P2 = new float[DEPTH_LAYERS * TWINKLE_BUCKETS];
	private static final float[] TWINKLE_P3 = new float[DEPTH_LAYERS * TWINKLE_BUCKETS];

	static {
		RandomSource rng = RandomSource.createThreadLocalInstance(0x7A1C3E9BL);
		for (int i = 0; i < DEPTH_LAYERS * TWINKLE_BUCKETS; i++) {
			TWINKLE_F1[i] = 0.45f + rng.nextFloat() * 0.65f;
			TWINKLE_F2[i] = 0.85f + rng.nextFloat() * 0.95f;
			TWINKLE_F3[i] = 1.40f + rng.nextFloat() * 1.15f;
			TWINKLE_P1[i] = rng.nextFloat() * Mth.TWO_PI;
			TWINKLE_P2[i] = rng.nextFloat() * Mth.TWO_PI;
			TWINKLE_P3[i] = rng.nextFloat() * Mth.TWO_PI;
		}
	}

	private final RenderSystem.AutoStorageIndexBuffer quadIndices;
	private final ShootingStarSystem shootingStars;
	private final AuroraSystem auroras;
	private final PlanetSystem planets;

	private final GpuBuffer[] starLayerBuffers = new GpuBuffer[DEPTH_LAYERS];
	private final int[][] bucketIndexOffset = new int[DEPTH_LAYERS][TWINKLE_BUCKETS];
	private final int[][] bucketIndexCount = new int[DEPTH_LAYERS][TWINKLE_BUCKETS];
	private final int[] layerTotalIndexCount = new int[DEPTH_LAYERS];

	private GpuBuffer milkyWayCloudsBuffer;
	private int milkyWayCloudVertexCount;

	private GpuBuffer milkyWayStarsBuffer;
	private int milkyWayStarsIndexCount;

	private GpuBuffer northStarBuffer;
	private int northStarIndexCount;

	private GpuBuffer lunarHaloBuffer;
	private int lunarHaloIndexCount;

	private GpuBuffer moonIceRingBuffer;
	private int moonIceRingIndexCount;

	private final BiomeSkyProfile.State biomeState = new BiomeSkyProfile.State();
	private final Matrix4f scratchMatrix = new Matrix4f();
	private final Vector4f scratchColor = new Vector4f();

	private long builtConfigVersion = -1L;
	private double currentTimeSeconds = 0.0;
	private double currentMcDays = 0.0;
	private float currentSunAngleRad = 0.0f;
	private float currentRainBrightness = 1.0f;
	private float cameraYawDeg = 0.0f;
	private float cameraPitchDeg = 0.0f;

	public EnhancedSkyRenderer() {
		this.quadIndices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		this.shootingStars = new ShootingStarSystem();
		this.auroras = new AuroraSystem();
		this.planets = new PlanetSystem();
		rebuildStaticBuffers(SkyConfig.get());
	}

	public void updateEnvironmentState(
		double timeSeconds,
		double mcDays,
		float sunAngleRad,
		float rainBrightness,
		BiomeSkyProfile.Category biomeCategory,
		double cameraY,
		float yawDeg,
		float pitchDeg,
		SkyConfig config
	) {
		this.currentTimeSeconds = timeSeconds;
		this.currentMcDays = mcDays;
		this.currentSunAngleRad = sunAngleRad;
		this.currentRainBrightness = rainBrightness;
		this.cameraYawDeg = yawDeg;
		this.cameraPitchDeg = pitchDeg;
		this.biomeState.update(biomeCategory, cameraY, timeSeconds, config);
	}

	private void ensureUpToDate(SkyConfig config) {
		long version = SkyConfig.getVersion();
		if (version != builtConfigVersion) {
			rebuildStaticBuffers(config);
		}
	}

	private void rebuildStaticBuffers(SkyConfig config) {
		closeStaticBuffers();
		buildStarDepthLayers(config);
		buildMilkyWay(config);
		this.northStarBuffer = buildNorthStar(config);
		this.lunarHaloBuffer = buildLunarHalo();
		this.moonIceRingBuffer = buildMoonIceRing();
		this.builtConfigVersion = SkyConfig.getVersion();
	}

	private void closeStaticBuffers() {
		for (int i = 0; i < DEPTH_LAYERS; i++) {
			if (starLayerBuffers[i] != null) {
				starLayerBuffers[i].close();
				starLayerBuffers[i] = null;
			}
			layerTotalIndexCount[i] = 0;
		}
		if (milkyWayCloudsBuffer != null) {
			milkyWayCloudsBuffer.close();
			milkyWayCloudsBuffer = null;
		}
		milkyWayCloudVertexCount = 0;
		if (milkyWayStarsBuffer != null) {
			milkyWayStarsBuffer.close();
			milkyWayStarsBuffer = null;
		}
		milkyWayStarsIndexCount = 0;
		if (northStarBuffer != null) {
			northStarBuffer.close();
			northStarBuffer = null;
		}
		if (lunarHaloBuffer != null) {
			lunarHaloBuffer.close();
			lunarHaloBuffer = null;
		}
		if (moonIceRingBuffer != null) {
			moonIceRingBuffer.close();
			moonIceRingBuffer = null;
		}
	}

	private void buildStarDepthLayers(SkyConfig config) {
		RandomSource random = RandomSource.createThreadLocalInstance(config.starSeed);
		int count = config.starCount;

		@SuppressWarnings("unchecked")
		ArrayList<StarData>[][] layerBuckets = new ArrayList[DEPTH_LAYERS][TWINKLE_BUCKETS];
		int[] layerQuads = new int[DEPTH_LAYERS];

		for (int l = 0; l < DEPTH_LAYERS; l++) {
			for (int b = 0; b < TWINKLE_BUCKETS; b++) {
				layerBuckets[l][b] = new ArrayList<>(count / (DEPTH_LAYERS * TWINKLE_BUCKETS) + 16);
			}
		}

		float tiltRad = config.milkyWayTiltDegrees * Mth.DEG_TO_RAD;
		Vector3f galacticNormal = new Vector3f(Mth.sin(tiltRad), Mth.cos(tiltRad), 0.16f).normalize();

		for (int i = 0; i < count; i++) {
			float dx = random.nextFloat() * 2.0f - 1.0f;
			float dy = random.nextFloat() * 2.0f - 1.0f;
			float dz = random.nextFloat() * 2.0f - 1.0f;
			float lenSq = Mth.lengthSquared(dx, dy, dz);
			if (lenSq <= 0.01f || lenSq >= 1.0f) {
				continue;
			}

			Vector3f dir = new Vector3f(dx, dy, dz).normalize();
			float tier = random.nextFloat();

			int layer;
			float sizeFactor;
			float alphaFactor;
			boolean pixelCross = false;

			if (tier < 0.56f) {
				layer = 0;
				sizeFactor = random.nextFloat() * 0.28f;
				alphaFactor = 0.34f + random.nextFloat() * 0.34f;
			} else if (tier < 0.89f) {
				layer = 1;
				sizeFactor = 0.26f + random.nextFloat() * 0.36f;
				alphaFactor = 0.64f + random.nextFloat() * 0.28f;
			} else {
				layer = 2;
				sizeFactor = 0.58f + random.nextFloat() * 0.42f;
				alphaFactor = 0.88f + random.nextFloat() * 0.12f;
				pixelCross = random.nextFloat() < 0.40f;
			}

			float planeProximity = 1.0f - Math.abs(dir.dot(galacticNormal));
			if (planeProximity > 0.84f) {
				alphaFactor = Math.min(1.0f, alphaFactor + 0.08f);
			}

			float radiusScale = LAYER_RADIUS[layer] / 100.0f;
			float size = Mth.lerp(sizeFactor, config.starMinSize, config.starMaxSize) * radiusScale;
			int color = pickStarColor(random, config, alphaFactor);
			float roll = pixelCross ? 0.0f : (float) (random.nextDouble() * Math.PI * 2.0);
			int bucket = random.nextInt(TWINKLE_BUCKETS);

			layerBuckets[layer][bucket].add(new StarData(dir, size, roll, color, pixelCross));
			layerQuads[layer] += pixelCross ? 5 : 1;
		}

		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f);
		Vector3f fallbackUp = new Vector3f(1.0f, 0.0f, 0.0f);

		for (int l = 0; l < DEPTH_LAYERS; l++) {
			if (layerQuads[l] == 0) {
				layerTotalIndexCount[l] = 0;
				starLayerBuffers[l] = null;
				continue;
			}

			int vertexBytes = layerQuads[l] * 4 * DefaultVertexFormat.POSITION_COLOR.getVertexSize();
			try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(vertexBytes)) {
				BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

				int runningIndex = 0;
				float radius = LAYER_RADIUS[l];

				for (int b = 0; b < TWINKLE_BUCKETS; b++) {
					bucketIndexOffset[l][b] = runningIndex;
					int bucketQuads = 0;

					for (StarData star : layerBuckets[l][b]) {
						Vector3f center = new Vector3f(star.dir).mul(radius);
						Vector3f refUp = Math.abs(star.dir.y) > 0.97f ? fallbackUp : up;
						Matrix3f rot = new Matrix3f()
							.rotateTowards(new Vector3f(center).negate(), refUp)
							.rotateZ(-star.roll);

						if (star.pixelCross) {
							float px = star.size * 0.82f;
							int r = ARGB.red(star.color);
							int g = ARGB.green(star.color);
							int bl = ARGB.blue(star.color);
							int a = ARGB.alpha(star.color);
							int armColor = ARGB.color((int) (a * 0.44f), r, g, bl);

							emitPixelAt(builder, center, rot, 0.0f, 0.0f, px, star.color);
							emitPixelAt(builder, center, rot, 1.0f, 0.0f, px, armColor);
							emitPixelAt(builder, center, rot, -1.0f, 0.0f, px, armColor);
							emitPixelAt(builder, center, rot, 0.0f, 1.0f, px, armColor);
							emitPixelAt(builder, center, rot, 0.0f, -1.0f, px, armColor);
							bucketQuads += 5;
						} else {
							emitStarQuad(builder, center, rot, star.size, star.size, star.color);
							bucketQuads += 1;
						}
					}

					int indices = bucketQuads * 6;
					bucketIndexCount[l][b] = indices;
					runningIndex += indices;
				}

				layerTotalIndexCount[l] = runningIndex;
				final int layerId = l;
				try (MeshData mesh = builder.buildOrThrow()) {
					starLayerBuffers[l] = RenderSystem.getDevice().createBuffer(
						() -> "Better Overworld Sky star layer " + layerId,
						GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
						mesh.vertexBuffer()
					);
				}
			}
		}
	}

	private static void emitStarQuad(
		BufferBuilder builder,
		Vector3f center,
		Matrix3f rot,
		float halfW,
		float halfH,
		int argb
	) {
		builder.addVertex(new Vector3f(halfW, -halfH, 0.0f).mul(rot).add(center)).setColor(argb);
		builder.addVertex(new Vector3f(halfW, halfH, 0.0f).mul(rot).add(center)).setColor(argb);
		builder.addVertex(new Vector3f(-halfW, halfH, 0.0f).mul(rot).add(center)).setColor(argb);
		builder.addVertex(new Vector3f(-halfW, -halfH, 0.0f).mul(rot).add(center)).setColor(argb);
	}

	private static void emitPixelAt(
		BufferBuilder builder,
		Vector3f center,
		Matrix3f rot,
		float gridX,
		float gridY,
		float halfPx,
		int argb
	) {
		float step = halfPx * 2.0f;
		float ox = gridX * step;
		float oy = gridY * step;
		builder.addVertex(new Vector3f(ox + halfPx, oy - halfPx, 0.0f).mul(rot).add(center)).setColor(argb);
		builder.addVertex(new Vector3f(ox + halfPx, oy + halfPx, 0.0f).mul(rot).add(center)).setColor(argb);
		builder.addVertex(new Vector3f(ox - halfPx, oy + halfPx, 0.0f).mul(rot).add(center)).setColor(argb);
		builder.addVertex(new Vector3f(ox - halfPx, oy - halfPx, 0.0f).mul(rot).add(center)).setColor(argb);
	}

	private static int pickStarColor(RandomSource random, SkyConfig config, float alphaFactor) {
		float r = 1.0f;
		float g = 1.0f;
		float b = 1.0f;
		if (config.enableStarColors) {
			float roll = random.nextFloat();
			float accum = 0.0f;
			int idx = 2;
			for (int i = 0; i < SPECTRAL_WEIGHTS.length; i++) {
				accum += SPECTRAL_WEIGHTS[i];
				if (roll <= accum) {
					idx = i;
					break;
				}
			}
			float sat = config.starColorSaturation;
			r = Mth.clamp(Mth.lerp(sat, 1.0f, SPECTRAL_PALETTE[idx][0]), 0.0f, 1.0f);
			g = Mth.clamp(Mth.lerp(sat, 1.0f, SPECTRAL_PALETTE[idx][1]), 0.0f, 1.0f);
			b = Mth.clamp(Mth.lerp(sat, 1.0f, SPECTRAL_PALETTE[idx][2]), 0.0f, 1.0f);
		}
		int a = (int) (Mth.clamp(alphaFactor, 0.0f, 1.0f) * 255.0f);
		return ARGB.color(a, (int) (r * 255.0f), (int) (g * 255.0f), (int) (b * 255.0f));
	}

	/**
	 * Emits 4 true triangles (12 vertices, 0 degenerate triangles) fading smoothly from centerColor
	 * at the center to alpha=0 along the entire perimeter. Uses 50% fewer GPU triangles than degenerate quads.
	 */
	private static void emitSoftCloudTriangles(
		BufferBuilder builder,
		Vector3f center,
		Matrix3f rot,
		float halfW,
		float halfH,
		int centerColor,
		int edgeZeroColor
	) {
		Vector3f p0 = new Vector3f(halfW, -halfH, 0.0f).mul(rot).add(center);
		Vector3f p1 = new Vector3f(halfW, halfH, 0.0f).mul(rot).add(center);
		Vector3f p2 = new Vector3f(-halfW, halfH, 0.0f).mul(rot).add(center);
		Vector3f p3 = new Vector3f(-halfW, -halfH, 0.0f).mul(rot).add(center);

		builder.addVertex(center).setColor(centerColor);
		builder.addVertex(p1).setColor(edgeZeroColor);
		builder.addVertex(p0).setColor(edgeZeroColor);

		builder.addVertex(center).setColor(centerColor);
		builder.addVertex(p2).setColor(edgeZeroColor);
		builder.addVertex(p1).setColor(edgeZeroColor);

		builder.addVertex(center).setColor(centerColor);
		builder.addVertex(p3).setColor(edgeZeroColor);
		builder.addVertex(p2).setColor(edgeZeroColor);

		builder.addVertex(center).setColor(centerColor);
		builder.addVertex(p0).setColor(edgeZeroColor);
		builder.addVertex(p3).setColor(edgeZeroColor);
	}

	private void buildMilkyWay(SkyConfig config) {
		int broadCloudPatches = 1400;
		int knotCloudPatches = 950;
		int dustStars = config.milkyWayDustStars;

		float tiltRad = config.milkyWayTiltDegrees * Mth.DEG_TO_RAD;
		Matrix3f galacticTilt = new Matrix3f().rotationZ(tiltRad).rotateY(0.52f);
		RandomSource random = RandomSource.createThreadLocalInstance(config.starSeed ^ 0x6A09E667L);

		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f);
		Vector3f fallbackUp = new Vector3f(1.0f, 0.0f, 0.0f);

		// Part A: Soft feathered cloud patches using TRIANGLES (zero degenerate triangles, no index buffer needed)
		int maxCloudVertices = (broadCloudPatches + knotCloudPatches) * 12;
		try (ByteBufferBuilder cloudByteBuf = ByteBufferBuilder.exactlySized(
			maxCloudVertices * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(cloudByteBuf, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
			int emittedVerts = 0;

			for (int i = 0; i < broadCloudPatches; i++) {
				float lon = random.nextFloat() * Mth.TWO_PI;
				float coreStrength = galacticCoreStrength(lon);
				float spreadWidth = 0.25f + 0.14f * coreStrength;
				float latOffset = ((random.nextFloat() + random.nextFloat() + random.nextFloat()) / 3.0f - 0.5f) * 2.0f * spreadWidth;
				float lat = galacticPlaneCenterLat(lon) + latOffset;

				float density = galacticCloudDensity(lon, lat, latOffset, spreadWidth, coreStrength);
				if (density < 0.07f) {
					continue;
				}

				Vector3f pos = spherePoint(lon, lat, MILKY_WAY_RADIUS, galacticTilt);
				Vector3f dir = new Vector3f(pos).normalize();
				Vector3f refUp = Math.abs(dir.y) > 0.97f ? fallbackUp : up;
				float roll = (float) (random.nextDouble() * Math.PI * 2.0);
				Matrix3f rot = new Matrix3f().rotateTowards(new Vector3f(pos).negate(), refUp).rotateZ(roll);

				float baseSize = 3.2f + random.nextFloat() * 2.4f;
				float halfW = baseSize * (1.15f + random.nextFloat() * 0.35f);
				float halfH = baseSize * (0.78f + random.nextFloat() * 0.25f);
				float alpha = density * (0.14f + 0.07f * random.nextFloat());
				int centerColor = milkyWayCloudColor(coreStrength, density, alpha, false);
				int edgeZero = ARGB.color(0, ARGB.red(centerColor), ARGB.green(centerColor), ARGB.blue(centerColor));
				emitSoftCloudTriangles(builder, pos, rot, halfW, halfH, centerColor, edgeZero);
				emittedVerts += 12;
			}

			for (int i = 0; i < knotCloudPatches; i++) {
				float lon = random.nextFloat() * Mth.TWO_PI;
				float coreStrength = galacticCoreStrength(lon);
				float spreadWidth = 0.15f + 0.09f * coreStrength;
				float side = random.nextBoolean() ? 1.0f : -1.0f;
				float distFromCenter = (0.030f + random.nextFloat() * spreadWidth * 0.78f);
				float latOffset = side * distFromCenter;
				float lat = galacticPlaneCenterLat(lon) + latOffset;

				float density = galacticCloudDensity(lon, lat, latOffset, spreadWidth, coreStrength);
				if (density < 0.13f) {
					continue;
				}

				Vector3f pos = spherePoint(lon, lat, MILKY_WAY_RADIUS - 0.35f, galacticTilt);
				Vector3f dir = new Vector3f(pos).normalize();
				Vector3f refUp = Math.abs(dir.y) > 0.97f ? fallbackUp : up;
				float roll = (float) (random.nextDouble() * Math.PI * 2.0);
				Matrix3f rot = new Matrix3f().rotateTowards(new Vector3f(pos).negate(), refUp).rotateZ(roll);

				float baseSize = 1.45f + random.nextFloat() * 1.15f;
				float halfW = baseSize * (1.1f + random.nextFloat() * 0.3f);
				float halfH = baseSize * (0.8f + random.nextFloat() * 0.25f);
				float alpha = density * (0.19f + 0.10f * random.nextFloat());
				int centerColor = milkyWayCloudColor(coreStrength, density, alpha, true);
				int edgeZero = ARGB.color(0, ARGB.red(centerColor), ARGB.green(centerColor), ARGB.blue(centerColor));
				emitSoftCloudTriangles(builder, pos, rot, halfW, halfH, centerColor, edgeZero);
				emittedVerts += 12;
			}

			if (emittedVerts > 0) {
				try (MeshData mesh = builder.buildOrThrow()) {
					this.milkyWayCloudVertexCount = mesh.drawState().vertexCount();
					this.milkyWayCloudsBuffer = RenderSystem.getDevice().createBuffer(
						() -> "Better Overworld Sky Milky Way clouds",
						GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
						mesh.vertexBuffer()
					);
				}
			}
		}

		// Part B: Crisp Vanilla+ micro-star dust grains (QUADS)
		if (dustStars > 0) {
			try (ByteBufferBuilder starByteBuf = ByteBufferBuilder.exactlySized(
				dustStars * 4 * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
			)) {
				BufferBuilder builder = new BufferBuilder(starByteBuf, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
				int emittedQuads = 0;

				for (int i = 0; i < dustStars; i++) {
					float lon = random.nextFloat() * Mth.TWO_PI;
					float coreStrength = galacticCoreStrength(lon);
					float spreadWidth = 0.22f + 0.10f * coreStrength;
					float latOffset = ((random.nextFloat() + random.nextFloat() + random.nextFloat()) / 3.0f - 0.5f) * 2.0f * spreadWidth;
					float lat = galacticPlaneCenterLat(lon) + latOffset;

					float density = galacticCloudDensity(lon, lat, latOffset, spreadWidth, coreStrength);
					if (random.nextFloat() > density * 1.15f) {
						continue;
					}

					Vector3f pos = spherePoint(lon, lat, MILKY_WAY_RADIUS - 0.7f, galacticTilt);
					Vector3f dir = new Vector3f(pos).normalize();
					Vector3f refUp = Math.abs(dir.y) > 0.97f ? fallbackUp : up;
					Matrix3f rot = new Matrix3f().rotateTowards(new Vector3f(pos).negate(), refUp);

					float size = 0.06f + random.nextFloat() * 0.085f;
					float alpha = Mth.clamp(0.26f + 0.65f * density * (0.5f + 0.5f * random.nextFloat()), 0.0f, 0.95f);

					int r = (int) Mth.lerp(coreStrength, 165.0f, 245.0f);
					int g = (int) Mth.lerp(coreStrength, 185.0f, 228.0f);
					int b = (int) Mth.lerp(coreStrength, 250.0f, 248.0f);
					int color = ARGB.color((int) (alpha * 255.0f), r, g, b);
					emitStarQuad(builder, pos, rot, size, size, color);
					emittedQuads++;
				}

				if (emittedQuads > 0) {
					try (MeshData mesh = builder.buildOrThrow()) {
						this.milkyWayStarsIndexCount = mesh.drawState().indexCount();
						this.milkyWayStarsBuffer = RenderSystem.getDevice().createBuffer(
							() -> "Better Overworld Sky Milky Way dust stars",
							GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
							mesh.vertexBuffer()
						);
					}
				}
			}
		}
	}

	private static float galacticCoreStrength(float lon) {
		float d = 0.5f + 0.5f * Mth.cos(lon - 1.15f);
		return d * d;
	}

	private static float galacticPlaneCenterLat(float lon) {
		return 0.045f * Mth.sin(lon * 2.0f + 0.35f) + 0.022f * Mth.cos(lon * 5.0f - 0.7f);
	}

	private static float galacticCloudDensity(float lon, float lat, float latOffset, float spreadWidth, float coreStrength) {
		float normLat = Math.abs(latOffset) / Math.max(0.05f, spreadWidth);
		float band = Mth.clamp(1.0f - normLat * normLat, 0.0f, 1.0f);

		float clump = 0.55f
			+ 0.24f * Mth.sin(lon * 4.0f + lat * 12.0f + 0.6f)
			+ 0.14f * Mth.cos(lon * 9.0f - lat * 18.0f - 1.2f)
			+ 0.09f * Mth.sin(lon * 15.0f + lat * 26.0f);

		float riftCenter = 0.015f * Mth.sin(lon * 3.0f - 0.4f) + 0.008f * Mth.cos(lon * 7.0f + 1.1f);
		float riftDist = (latOffset - riftCenter) / 0.048f;
		float riftDepth = (0.48f + 0.40f * coreStrength) * (float) Math.exp(-(riftDist * riftDist));
		float riftMask = Mth.clamp(1.0f - riftDepth, 0.12f, 1.0f);

		return Mth.clamp(band * clump * riftMask * (0.68f + 0.52f * coreStrength), 0.0f, 1.0f);
	}

	private static int milkyWayCloudColor(float coreStrength, float density, float alpha, boolean isKnot) {
		float warm = Mth.clamp(coreStrength * 0.85f + (isKnot ? 0.15f : 0.0f), 0.0f, 1.0f);
		int r = (int) Mth.lerp(warm, isKnot ? 132 : 82, isKnot ? 228 : 178);
		int g = (int) Mth.lerp(warm, isKnot ? 152 : 104, isKnot ? 210 : 168);
		int b = (int) Mth.lerp(warm, isKnot ? 218 : 176, isKnot ? 236 : 212);
		int a = (int) (Mth.clamp(alpha * (0.75f + 0.25f * density), 0.0f, 1.0f) * 255.0f);
		return ARGB.color(a, r, g, b);
	}

	private static Vector3f spherePoint(float lon, float lat, float radius, Matrix3f tilt) {
		float cosLat = Mth.cos(lat);
		Vector3f p = new Vector3f(
			Mth.cos(lon) * cosLat * radius,
			Mth.sin(lat) * radius,
			Mth.sin(lon) * cosLat * radius
		);
		return p.mul(tilt);
	}

	private GpuBuffer buildNorthStar(SkyConfig config) {
		float elevRad = config.northStarElevationDegrees * Mth.DEG_TO_RAD;
		Vector3f dir = new Vector3f(0.0f, Mth.sin(elevRad), -Mth.cos(elevRad)).normalize();
		Vector3f center = new Vector3f(dir).mul(NORTH_STAR_RADIUS);
		Matrix3f rot = new Matrix3f().rotateTowards(new Vector3f(center).negate(), new Vector3f(0.0f, 1.0f, 0.0f));

		float px = config.northStarSize * 0.42f * (NORTH_STAR_RADIUS / 100.0f);
		int quadCount = 25;

		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(
			quadCount * 4 * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

			int cCore = ARGB.color(255, 255, 255, 255);
			int cInner = ARGB.color(235, 226, 246, 255);
			int cDiag = ARGB.color(130, 190, 232, 255);
			int cMid = ARGB.color(160, 196, 238, 255);
			int cTip = ARGB.color(72, 165, 220, 255);
			int cGlow = ARGB.color(36, 145, 205, 255);

			emitPixelAt(builder, center, rot, 0, 0, px, cCore);

			emitPixelAt(builder, center, rot, 1, 0, px, cInner);
			emitPixelAt(builder, center, rot, -1, 0, px, cInner);
			emitPixelAt(builder, center, rot, 0, 1, px, cInner);
			emitPixelAt(builder, center, rot, 0, -1, px, cInner);

			emitPixelAt(builder, center, rot, 1, 1, px, cDiag);
			emitPixelAt(builder, center, rot, -1, 1, px, cDiag);
			emitPixelAt(builder, center, rot, 1, -1, px, cDiag);
			emitPixelAt(builder, center, rot, -1, -1, px, cDiag);

			emitPixelAt(builder, center, rot, 2, 0, px, cMid);
			emitPixelAt(builder, center, rot, -2, 0, px, cMid);
			emitPixelAt(builder, center, rot, 0, 2, px, cMid);
			emitPixelAt(builder, center, rot, 0, -2, px, cMid);

			emitPixelAt(builder, center, rot, 3, 0, px, cTip);
			emitPixelAt(builder, center, rot, -3, 0, px, cTip);
			emitPixelAt(builder, center, rot, 0, 3, px, cTip);
			emitPixelAt(builder, center, rot, 0, -3, px, cTip);

			emitPixelAt(builder, center, rot, 2, 1, px, cGlow);
			emitPixelAt(builder, center, rot, 2, -1, px, cGlow);
			emitPixelAt(builder, center, rot, -2, 1, px, cGlow);
			emitPixelAt(builder, center, rot, -2, -1, px, cGlow);
			emitPixelAt(builder, center, rot, 1, 2, px, cGlow);
			emitPixelAt(builder, center, rot, -1, 2, px, cGlow);
			emitPixelAt(builder, center, rot, 1, -2, px, cGlow);
			emitPixelAt(builder, center, rot, -1, -2, px, cGlow);

			try (MeshData mesh = builder.buildOrThrow()) {
				northStarIndexCount = mesh.drawState().indexCount();
				return RenderSystem.getDevice().createBuffer(
					() -> "Better Overworld Sky pixel North Star",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
					mesh.vertexBuffer()
				);
			}
		}
	}

	private GpuBuffer buildLunarHalo() {
		float[] radii = {0.0f, 0.22f, 0.44f, 0.68f, 0.86f, 1.0f};
		int[] colors = {
			ARGB.color(195, 236, 244, 255),
			ARGB.color(135, 212, 230, 255),
			ARGB.color(68, 178, 208, 248),
			ARGB.color(24, 145, 185, 238),
			ARGB.color(6, 120, 162, 225),
			ARGB.color(0, 105, 148, 215)
		};

		int rings = radii.length - 1;
		int segments = 32;
		int totalQuads = rings * segments;

		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(
			totalQuads * 4 * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

			for (int ring = 0; ring < rings; ring++) {
				float rIn = radii[ring];
				float rOut = radii[ring + 1];
				int cIn = colors[ring];
				int cOut = colors[ring + 1];

				for (int i = 0; i < segments; i++) {
					float a0 = (float) i / segments * Mth.TWO_PI;
					float a1 = (float) (i + 1) / segments * Mth.TWO_PI;

					float cos0 = Mth.cos(a0);
					float sin0 = Mth.sin(a0);
					float cos1 = Mth.cos(a1);
					float sin1 = Mth.sin(a1);

					builder.addVertex(cos0 * rIn, 0.0f, sin0 * rIn).setColor(cIn);
					builder.addVertex(cos1 * rIn, 0.0f, sin1 * rIn).setColor(cIn);
					builder.addVertex(cos1 * rOut, 0.0f, sin1 * rOut).setColor(cOut);
					builder.addVertex(cos0 * rOut, 0.0f, sin0 * rOut).setColor(cOut);
				}
			}

			try (MeshData mesh = builder.buildOrThrow()) {
				lunarHaloIndexCount = mesh.drawState().indexCount();
				return RenderSystem.getDevice().createBuffer(
					() -> "Better Overworld Sky lunar halo",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
					mesh.vertexBuffer()
				);
			}
		}
	}

	/**
	 * Builds a subtle pixel-art 22° ice-crystal lunar ring with faint lateral paraselenes (moon dogs),
	 * visible only in cold/frozen biomes on clear nights.
	 */
	private GpuBuffer buildMoonIceRing() {
		int ringPixels = 36;
		int moonDogPixels = 10; // 5 pixels on left + 5 pixels on right
		int totalQuads = ringPixels + moonDogPixels;

		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(
			totalQuads * 4 * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

			float ringRadius = 1.0f;
			float pxHalf = 0.036f;

			// Crisp spaced pixel-art ring segments
			for (int i = 0; i < ringPixels; i++) {
				float angle = (float) i / ringPixels * Mth.TWO_PI;
				float x = Mth.cos(angle) * ringRadius;
				float z = Mth.sin(angle) * ringRadius;

				// Slightly brighter near left/right (0 and PI) like real hexagonal ice crystal refraction
				float lateral = Math.abs(Mth.cos(angle));
				int alpha = (int) (42 + 48 * lateral * lateral);
				int color = ARGB.color(alpha, 185, 225, 255);

				builder.addVertex(x - pxHalf, 0.0f, z - pxHalf).setColor(color);
				builder.addVertex(x + pxHalf, 0.0f, z - pxHalf).setColor(color);
				builder.addVertex(x + pxHalf, 0.0f, z + pxHalf).setColor(color);
				builder.addVertex(x - pxHalf, 0.0f, z + pxHalf).setColor(color);
			}

			// Subtle pixel-art paraselenes (moon dogs) on left (-X) and right (+X) edges of the 22° ring
			float[] sideSigns = {-1.0f, 1.0f};
			float dogPx = 0.048f;
			int dogCore = ARGB.color(130, 215, 240, 255);
			int dogArm = ARGB.color(68, 175, 220, 255);
			for (float sign : sideSigns) {
				float cx = sign * ringRadius;
				emitHorizontalPixel(builder, cx, 0.0f, dogPx, dogCore);
				emitHorizontalPixel(builder, cx + sign * dogPx * 2.0f, 0.0f, dogPx * 0.85f, dogArm);
				emitHorizontalPixel(builder, cx - sign * dogPx * 2.0f, 0.0f, dogPx * 0.85f, dogArm);
				emitHorizontalPixel(builder, cx, dogPx * 2.0f, dogPx * 0.85f, dogArm);
				emitHorizontalPixel(builder, cx, -dogPx * 2.0f, dogPx * 0.85f, dogArm);
			}

			try (MeshData mesh = builder.buildOrThrow()) {
				moonIceRingIndexCount = mesh.drawState().indexCount();
				return RenderSystem.getDevice().createBuffer(
					() -> "Better Overworld Sky lunar ice ring",
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
					mesh.vertexBuffer()
				);
			}
		}
	}

	private static void emitHorizontalPixel(BufferBuilder builder, float cx, float cz, float half, int argb) {
		builder.addVertex(cx - half, 0.0f, cz - half).setColor(argb);
		builder.addVertex(cx + half, 0.0f, cz - half).setColor(argb);
		builder.addVertex(cx + half, 0.0f, cz + half).setColor(argb);
		builder.addVertex(cx - half, 0.0f, cz + half).setColor(argb);
	}

	public void renderLunarHalo(RenderPass renderPass, MoonPhase moonPhase, float rainBrightness, PoseStack poseStack) {
		SkyConfig config = SkyConfig.get();
		if (!config.enabled || !config.enableLunarHalo || config.lunarHaloOpacity <= 0.005f) {
			return;
		}
		ensureUpToDate(config);
		if (lunarHaloBuffer == null || lunarHaloIndexCount == 0) {
			return;
		}

		float phaseDistanceFromFull = Math.min(moonPhase.index(), 8 - moonPhase.index()) / 4.0f;
		float phaseFactor = Mth.lerp(phaseDistanceFromFull, 1.0f, 0.16f);
		float alpha = config.lunarHaloOpacity * biomeState.haloOpacityMult * phaseFactor * rainBrightness;
		if (alpha <= 0.005f) {
			return;
		}

		float haloSize = 20.0f * config.lunarHaloScale * biomeState.haloScaleMult;

		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		mvStack.pushMatrix();
		mvStack.mul(poseStack.last().pose());
		mvStack.translate(0.0f, 100.4f, 0.0f);
		mvStack.scale(haloSize, 1.0f, haloSize);

		scratchMatrix.set(mvStack);
		scratchColor.set(alpha * biomeState.haloR, alpha * biomeState.haloG, alpha * biomeState.haloB, alpha);
		GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);

		GpuBuffer indexBuffer = quadIndices.getBuffer(lunarHaloIndexCount);
		renderPass.pushDebugGroup(() -> "Better Overworld Sky lunar halo");
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(SkyPipelines.SKY_ADDITIVE_QUADS));
		RenderSystem.bindDefaultUniforms(renderPass);
		renderPass.setUniform("DynamicTransforms", dynamicSlice);
		renderPass.setVertexBuffer(0, lunarHaloBuffer.slice());
		renderPass.setIndexBuffer(indexBuffer, quadIndices.type());
		renderPass.drawIndexed(lunarHaloIndexCount, 1, 0, 0, 0);
		renderPass.popDebugGroup();

		mvStack.popMatrix();

		// 22° pixel-art ice-crystal lunar ring in cold/frozen biomes (reuses already-bound SKY_ADDITIVE_QUADS)
		if (config.enableColdMoonIceRing && biomeState.iceHaloFactor > 0.01f && moonIceRingBuffer != null && moonIceRingIndexCount > 0) {
			float iceAlpha = Mth.clamp(biomeState.iceHaloFactor * phaseFactor * rainBrightness * 0.55f, 0.0f, 0.75f);
			if (iceAlpha > 0.008f) {
				float iceRingRadius = 20.0f * 1.48f;
				mvStack.pushMatrix();
				mvStack.mul(poseStack.last().pose());
				mvStack.translate(0.0f, 100.6f, 0.0f);
				mvStack.scale(iceRingRadius, 1.0f, iceRingRadius);

				scratchMatrix.set(mvStack);
				scratchColor.set(iceAlpha, iceAlpha, iceAlpha, iceAlpha);
				GpuBufferSlice iceSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);

				GpuBuffer iceIndexBuffer = quadIndices.getBuffer(moonIceRingIndexCount);
				renderPass.pushDebugGroup(() -> "Better Overworld Sky lunar ice ring");
				renderPass.setUniform("DynamicTransforms", iceSlice);
				renderPass.setVertexBuffer(0, moonIceRingBuffer.slice());
				renderPass.setIndexBuffer(iceIndexBuffer, quadIndices.type());
				renderPass.drawIndexed(moonIceRingIndexCount, 1, 0, 0, 0);
				renderPass.popDebugGroup();

				mvStack.popMatrix();
			}
		}
	}

	public boolean renderNightSky(RenderPass renderPass, float starBrightness, PoseStack starPoseStack) {
		SkyConfig config = SkyConfig.get();
		if (!config.enabled) {
			return false;
		}
		ensureUpToDate(config);

		float nightFactor = Mth.clamp(starBrightness * 2.0f, 0.0f, 1.0f);
		float boostedBrightness = Mth.clamp(starBrightness * config.starBrightnessMultiplier * biomeState.starBrightness, 0.0f, 2.0f);
		float mwOpacity = Mth.clamp(nightFactor * config.milkyWayOpacity * biomeState.milkyWayMult, 0.0f, 1.15f);

		// 1. Milky Way soft clouds (TRIANGLES pipeline - 0 degenerate triangles)
		if (config.enableMilkyWay && milkyWayCloudsBuffer != null && milkyWayCloudVertexCount > 0 && mwOpacity > 0.004f) {
			renderMilkyWayClouds(renderPass, mwOpacity, starPoseStack, config);
		}

		// Bind SKY_ADDITIVE_QUADS & default uniforms ONCE for all remaining quad-based sky layers
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(SkyPipelines.SKY_ADDITIVE_QUADS));
		RenderSystem.bindDefaultUniforms(renderPass);

		// 2. Milky Way crisp pixel-art micro-stars
		if (config.enableMilkyWay && milkyWayStarsBuffer != null && milkyWayStarsIndexCount > 0 && mwOpacity > 0.004f) {
			renderMilkyWayStars(renderPass, mwOpacity, starPoseStack, config);
		}

		// 3. 3-Layer parallax twinkling stars
		boolean renderedCustomStars = false;
		if (config.enableCustomStars) {
			renderParallaxStarLayers(renderPass, boostedBrightness, starPoseStack, config);
			renderedCustomStars = true;
		}

		// 4. Naked-eye Planets (cached ephemerides)
		planets.render(renderPass, quadIndices, currentSunAngleRad, nightFactor, currentRainBrightness, currentMcDays, config);

		// 5. Pixel-art North Star (Polaris)
		if (config.enableNorthStar && northStarBuffer != null && northStarIndexCount > 0) {
			float polarisBright = Mth.clamp(nightFactor * 0.95f * config.starBrightnessMultiplier * biomeState.starBrightness, 0.0f, 1.7f);
			renderNorthStar(renderPass, polarisBright, config);
		}

		// 6. Shooting Stars & Cold-Biome Auroras
		shootingStars.render(renderPass, quadIndices, currentTimeSeconds, nightFactor, biomeState.shootingStarFreqMult, config);
		auroras.render(renderPass, quadIndices, currentTimeSeconds, nightFactor, biomeState, config);

		return renderedCustomStars;
	}

	private void applyLayerParallax(Matrix4fStack mvStack, float layerParallax, SkyConfig config) {
		float strength = config.starParallaxStrength * layerParallax;
		if (Math.abs(strength) <= 0.0001f) {
			return;
		}
		float yawRad = cameraYawDeg * Mth.DEG_TO_RAD;
		float pitchRad = cameraPitchDeg * Mth.DEG_TO_RAD;
		mvStack.rotateY(-yawRad * strength);
		mvStack.rotateX(-pitchRad * strength * 0.55f);
	}

	private void renderMilkyWayClouds(RenderPass renderPass, float opacity, PoseStack starPoseStack, SkyConfig config) {
		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		mvStack.pushMatrix();
		applyLayerParallax(mvStack, MILKY_WAY_PARALLAX, config);
		mvStack.mul(starPoseStack.last().pose());

		scratchMatrix.set(mvStack);
		scratchColor.set(opacity * biomeState.mwR, opacity * biomeState.mwG, opacity * biomeState.mwB, opacity);
		GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);

		renderPass.pushDebugGroup(() -> "Better Overworld Sky Milky Way clouds");
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(SkyPipelines.SKY_ADDITIVE_TRIANGLES));
		RenderSystem.bindDefaultUniforms(renderPass);
		renderPass.setUniform("DynamicTransforms", dynamicSlice);
		renderPass.setVertexBuffer(0, milkyWayCloudsBuffer.slice());
		renderPass.draw(milkyWayCloudVertexCount, 1, 0, 0);
		renderPass.popDebugGroup();

		mvStack.popMatrix();
	}

	private void renderMilkyWayStars(RenderPass renderPass, float opacity, PoseStack starPoseStack, SkyConfig config) {
		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		mvStack.pushMatrix();
		applyLayerParallax(mvStack, MILKY_WAY_PARALLAX, config);
		mvStack.mul(starPoseStack.last().pose());

		scratchMatrix.set(mvStack);
		scratchColor.set(opacity * biomeState.mwR, opacity * biomeState.mwG, opacity * biomeState.mwB, opacity);
		GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);

		GpuBuffer indexBuffer = quadIndices.getBuffer(milkyWayStarsIndexCount);
		renderPass.pushDebugGroup(() -> "Better Overworld Sky Milky Way stars");
		renderPass.setUniform("DynamicTransforms", dynamicSlice);
		renderPass.setVertexBuffer(0, milkyWayStarsBuffer.slice());
		renderPass.setIndexBuffer(indexBuffer, quadIndices.type());
		renderPass.drawIndexed(milkyWayStarsIndexCount, 1, 0, 0, 0);
		renderPass.popDebugGroup();

		mvStack.popMatrix();
	}

	private void renderParallaxStarLayers(
		RenderPass renderPass,
		float brightness,
		PoseStack starPoseStack,
		SkyConfig config
	) {
		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		renderPass.pushDebugGroup(() -> "Better Overworld Sky parallax stars");

		float speed = config.twinkleSpeed;
		float amp = Mth.clamp(config.twinkleAmplitude * biomeState.twinkleMult, 0.0f, 0.85f);
		boolean doTwinkle = config.enableTwinkle && amp > 0.001f;

		for (int l = 0; l < DEPTH_LAYERS; l++) {
			GpuBuffer buffer = starLayerBuffers[l];
			int totalIndices = layerTotalIndexCount[l];
			if (buffer == null || totalIndices <= 0) {
				continue;
			}

			mvStack.pushMatrix();
			applyLayerParallax(mvStack, LAYER_PARALLAX[l], config);
			mvStack.mul(starPoseStack.last().pose());
			scratchMatrix.set(mvStack);

			GpuBuffer indexBuffer = quadIndices.getBuffer(totalIndices);
			renderPass.setVertexBuffer(0, buffer.slice());
			renderPass.setIndexBuffer(indexBuffer, quadIndices.type());

			if (!doTwinkle) {
				scratchColor.set(brightness * biomeState.starR, brightness * biomeState.starG, brightness * biomeState.starB, brightness);
				GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);
				renderPass.setUniform("DynamicTransforms", dynamicSlice);
				renderPass.drawIndexed(totalIndices, 1, 0, 0, 0);
			} else {
				for (int b = 0; b < TWINKLE_BUCKETS; b++) {
					int count = bucketIndexCount[l][b];
					if (count <= 0) {
						continue;
					}

					int idx = l * TWINKLE_BUCKETS + b;
					double t = currentTimeSeconds * speed;

					float wave = 0.50f * Mth.sin((float) (t * TWINKLE_F1[idx] + TWINKLE_P1[idx]))
						+ 0.34f * Mth.sin((float) (t * TWINKLE_F2[idx] + TWINKLE_P2[idx]))
						+ 0.16f * Mth.cos((float) (t * TWINKLE_F3[idx] + TWINKLE_P3[idx]));

					float shaped = wave * (0.75f + 0.25f * Math.abs(wave));
					float mod = Mth.clamp(brightness * (1.0f + shaped * amp), 0.08f, 2.0f);

					scratchColor.set(mod * biomeState.starR, mod * biomeState.starG, mod * biomeState.starB, mod);
					GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);
					renderPass.setUniform("DynamicTransforms", dynamicSlice);
					renderPass.drawIndexed(count, 1, bucketIndexOffset[l][b], 0, 0);
				}
			}

			mvStack.popMatrix();
		}

		renderPass.popDebugGroup();
	}

	private void renderNorthStar(RenderPass renderPass, float brightness, SkyConfig config) {
		float shimmer = config.enableTwinkle
			? 1.0f + 0.09f * Mth.sin((float) (currentTimeSeconds * config.twinkleSpeed * 0.85))
			: 1.0f;
		float mod = Mth.clamp(brightness * shimmer, 0.0f, 1.7f);

		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		mvStack.pushMatrix();
		applyLayerParallax(mvStack, LAYER_PARALLAX[2] * 0.65f, config);

		scratchMatrix.set(mvStack);
		scratchColor.set(mod, mod, mod, mod);
		GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);

		GpuBuffer indexBuffer = quadIndices.getBuffer(northStarIndexCount);
		renderPass.pushDebugGroup(() -> "Better Overworld Sky North Star");
		renderPass.setUniform("DynamicTransforms", dynamicSlice);
		renderPass.setVertexBuffer(0, northStarBuffer.slice());
		renderPass.setIndexBuffer(indexBuffer, quadIndices.type());
		renderPass.drawIndexed(northStarIndexCount, 1, 0, 0, 0);
		renderPass.popDebugGroup();

		mvStack.popMatrix();
	}

	@Override
	public void close() {
		closeStaticBuffers();
		shootingStars.close();
		auroras.close();
		planets.close();
	}

	private record StarData(Vector3f dir, float size, float roll, int color, boolean pixelCross) {
	}
}
