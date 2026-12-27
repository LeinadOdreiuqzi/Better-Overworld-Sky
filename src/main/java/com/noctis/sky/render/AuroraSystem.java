package com.noctis.sky.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.noctis.sky.config.NoctisConfig;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

/**
 * Cold-biome northern lights (auroras) built from pre-baked static faceted vertical curtain ribbons.
 * Smoothly fades in/out based on biome temperature and night brightness, with zero per-frame mesh rebuilds.
 */
public final class AuroraSystem implements AutoCloseable {
	private static final int RIBBON_COUNT = 3;
	private static final int SEGMENTS_PER_RIBBON = 28;

	private final GpuBuffer[] ribbonBuffers = new GpuBuffer[RIBBON_COUNT];
	private final int[] ribbonIndexCounts = new int[RIBBON_COUNT];

	private float smoothedPresence = 0.0f;
	private double lastTimeSeconds = -1.0;

	public AuroraSystem() {
		// 3 layered curtains in the northern sky (-Z) with Vanilla+ emerald -> teal -> faint violet gradients
		ribbonBuffers[0] = buildRibbon(0, 92.0f, 34.0f, 24.0f, 1.35f, 0.0f);
		ribbonBuffers[1] = buildRibbon(1, 88.0f, 40.0f, 20.0f, 1.10f, 1.9f);
		ribbonBuffers[2] = buildRibbon(2, 95.0f, 28.0f, 18.0f, 1.55f, 3.7f);
	}

	private GpuBuffer buildRibbon(int idx, float radius, float baseHeight, float curtainHeight, float arcSpanRad, float waveOffset) {
		// Each segment has 2 stacked vertical quads (lower bright band + upper fading violet band)
		int quadCount = SEGMENTS_PER_RIBBON * 2;
		int vertexCount = quadCount * 4;

		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(
			vertexCount * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

			for (int i = 0; i < SEGMENTS_PER_RIBBON; i++) {
				float u0 = (float) i / SEGMENTS_PER_RIBBON;
				float u1 = (float) (i + 1) / SEGMENTS_PER_RIBBON;

				// Smooth edge fade at left & right ends of the curtain
				float edge0 = Mth.sin(u0 * Mth.PI);
				float edge1 = Mth.sin(u1 * Mth.PI);
				edge0 *= edge0;
				edge1 *= edge1;

				// Subtle undulating shimmer along the curtain
				float wave0 = 0.72f + 0.28f * Mth.sin(u0 * Mth.TWO_PI * 3.0f + waveOffset);
				float wave1 = 0.72f + 0.28f * Mth.sin(u1 * Mth.TWO_PI * 3.0f + waveOffset);

				float a0 = edge0 * wave0;
				float a1 = edge1 * wave1;

				// Azimuth centered around North (-Z -> angle = -PI/2 in X/Z plane where x=cos, z=sin)
				float angle0 = -Mth.HALF_PI + (u0 - 0.5f) * arcSpanRad;
				float angle1 = -Mth.HALF_PI + (u1 - 0.5f) * arcSpanRad;

				// Gentle ribbon meander in radius and height
				float r0 = radius + Mth.sin(u0 * Mth.TWO_PI * 2.0f + waveOffset) * 7.5f;
				float r1 = radius + Mth.sin(u1 * Mth.TWO_PI * 2.0f + waveOffset) * 7.5f;

				float yBot0 = baseHeight + Mth.cos(u0 * Mth.TWO_PI * 1.5f + waveOffset) * 3.5f;
				float yBot1 = baseHeight + Mth.cos(u1 * Mth.TWO_PI * 1.5f + waveOffset) * 3.5f;

				float yMid0 = yBot0 + curtainHeight * 0.42f;
				float yMid1 = yBot1 + curtainHeight * 0.42f;

				float yTop0 = yBot0 + curtainHeight;
				float yTop1 = yBot1 + curtainHeight;

				float x0 = Mth.cos(angle0) * r0;
				float z0 = Mth.sin(angle0) * r0;
				float x1 = Mth.cos(angle1) * r1;
				float z1 = Mth.sin(angle1) * r1;

				// Slight inward lean toward zenith for upper tips
				float lean = 0.88f;
				float x0Top = x0 * lean;
				float z0Top = z0 * lean;
				float x1Top = x1 * lean;
				float z1Top = z1 * lean;

				float x0Mid = Mth.lerp(0.45f, x0, x0Top);
				float z0Mid = Mth.lerp(0.45f, z0, z0Top);
				float x1Mid = Mth.lerp(0.45f, x1, x1Top);
				float z1Mid = Mth.lerp(0.45f, z1, z1Top);

				// Vanilla+ palette: crisp emerald-green base -> aqua-teal core -> soft violet top fade
				int botColor0 = ARGB.color((int) (a0 * 220), 62, 235, 145);
				int botColor1 = ARGB.color((int) (a1 * 220), 62, 235, 145);

				int midColor0 = ARGB.color((int) (a0 * 155), 75, 195, 225);
				int midColor1 = ARGB.color((int) (a1 * 155), 75, 195, 225);

				int topColor0 = ARGB.color(0, 145, 90, 235);
				int topColor1 = ARGB.color(0, 145, 90, 235);

				// Lower band (emerald -> teal)
				builder.addVertex(x0, yBot0, z0).setColor(botColor0);
				builder.addVertex(x1, yBot1, z1).setColor(botColor1);
				builder.addVertex(x1Mid, yMid1, z1Mid).setColor(midColor1);
				builder.addVertex(x0Mid, yMid0, z0Mid).setColor(midColor0);

				// Upper band (teal -> fading violet)
				builder.addVertex(x0Mid, yMid0, z0Mid).setColor(midColor0);
				builder.addVertex(x1Mid, yMid1, z1Mid).setColor(midColor1);
				builder.addVertex(x1Top, yTop1, z1Top).setColor(topColor1);
				builder.addVertex(x0Top, yTop0, z0Top).setColor(topColor0);
			}

			try (MeshData mesh = builder.buildOrThrow()) {
				ribbonIndexCounts[idx] = mesh.drawState().indexCount();
				return RenderSystem.getDevice().createBuffer(
					() -> "Noctis aurora ribbon " + idx,
					GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST,
					mesh.vertexBuffer()
				);
			}
		}
	}

	public void render(
		RenderPass renderPass,
		RenderSystem.AutoStorageIndexBuffer quadIndices,
		double timeSeconds,
		float starBrightness,
		boolean inColdBiome,
		NoctisConfig config
	) {
		float dt = 0.0f;
		if (lastTimeSeconds >= 0.0) {
			dt = (float) Math.max(0.0, Math.min(0.25, timeSeconds - lastTimeSeconds));
		}
		lastTimeSeconds = timeSeconds;

		float target = (config.enableAuroras && inColdBiome && starBrightness > 0.15f)
			? Mth.clamp((starBrightness - 0.15f) / 0.55f, 0.0f, 1.0f)
			: 0.0f;

		// Smooth 3-second fade in/out when crossing biome borders or dawn/dusk
		float blend = Math.min(1.0f, dt * 0.45f);
		smoothedPresence = Mth.lerp(blend, smoothedPresence, target);

		if (smoothedPresence <= 0.005f || config.auroraOpacity <= 0.005f) {
			return;
		}

		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		renderPass.pushDebugGroup(() -> "Noctis auroras");
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(NoctisPipelines.SKY_ADDITIVE_QUADS));
		RenderSystem.bindDefaultUniforms(renderPass);

		for (int i = 0; i < RIBBON_COUNT; i++) {
			float phase = (float) (timeSeconds * (0.12 + i * 0.04) + i * 2.1);
			float yawDrift = Mth.sin(phase * 0.65f) * 0.11f;
			float verticalBreath = 1.0f + Mth.sin(phase * 1.1f) * 0.08f;
			float pulse = 0.72f + 0.28f * Mth.sin(phase * 0.85f + i);

			float alpha = smoothedPresence * config.auroraOpacity * pulse * (1.0f - i * 0.14f);
			if (alpha <= 0.004f) {
				continue;
			}

			mvStack.pushMatrix();
			mvStack.rotateY(yawDrift);
			mvStack.scale(1.0f, verticalBreath, 1.0f);

			GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(
				new Matrix4f(mvStack),
				new Vector4f(alpha, alpha, alpha, alpha)
			);

			GpuBuffer indexBuffer = quadIndices.getBuffer(ribbonIndexCounts[i]);
			renderPass.setUniform("DynamicTransforms", dynamicSlice);
			renderPass.setVertexBuffer(0, ribbonBuffers[i].slice());
			renderPass.setIndexBuffer(indexBuffer, quadIndices.type());
			renderPass.drawIndexed(ribbonIndexCounts[i], 1, 0, 0, 0);

			mvStack.popMatrix();
		}

		renderPass.popDebugGroup();
	}

	@Override
	public void close() {
		for (GpuBuffer buffer : ribbonBuffers) {
			if (buffer != null) {
				buffer.close();
			}
		}
	}
}
