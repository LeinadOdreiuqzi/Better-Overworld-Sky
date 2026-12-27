package com.betteroverworldsky.render;

import com.betteroverworldsky.config.SkyConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Zero-allocation shooting star pool using a single pre-baked static tapered streak quad.
 */
public final class ShootingStarSystem implements AutoCloseable {
	private static final int MAX_POOL = 8;
	private static final float SKY_RADIUS = 96.0f;

	private final GpuBuffer streakBuffer;
	private final Meteor[] pool = new Meteor[MAX_POOL];
	private final RandomSource random = RandomSource.createThreadLocalInstance(0x5EED1234L);

	private double lastTimeSeconds = -1.0;
	private float spawnCooldownSeconds = 6.0f;

	// Scratch math objects for zero per-frame allocations
	private final Vector3f scratchPos = new Vector3f();
	private final Vector3f scratchTangent = new Vector3f();
	private final Vector3f scratchNormal = new Vector3f();
	private final Vector3f scratchRight = new Vector3f();
	private final Matrix4f scratchBasis = new Matrix4f();
	private final Matrix4f scratchMatrix = new Matrix4f();
	private final Vector4f scratchColor = new Vector4f();

	public ShootingStarSystem() {
		for (int i = 0; i < MAX_POOL; i++) {
			pool[i] = new Meteor();
		}
		this.streakBuffer = buildUnitStreakQuad();
	}

	private static GpuBuffer buildUnitStreakQuad() {
		int vertexCount = 8;
		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(
			vertexCount * DefaultVertexFormat.POSITION_COLOR.getVertexSize()
		)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);

			int headCore = ARGB.color(255, 245, 252, 255);
			int tailCore = ARGB.color(0, 140, 200, 255);

			float coreHalfWidth = 0.14f;
			builder.addVertex(-coreHalfWidth, 0.0f, 0.0f).setColor(headCore);
			builder.addVertex(coreHalfWidth, 0.0f, 0.0f).setColor(headCore);
			builder.addVertex(coreHalfWidth * 0.2f, 0.0f, -1.0f).setColor(tailCore);
			builder.addVertex(-coreHalfWidth * 0.2f, 0.0f, -1.0f).setColor(tailCore);

			int headGlow = ARGB.color(115, 190, 230, 255);
			int tailGlow = ARGB.color(0, 110, 175, 255);
			float glowHalfWidth = 0.36f;
			builder.addVertex(-glowHalfWidth, -0.01f, 0.04f).setColor(headGlow);
			builder.addVertex(glowHalfWidth, -0.01f, 0.04f).setColor(headGlow);
			builder.addVertex(glowHalfWidth * 0.25f, -0.01f, -1.05f).setColor(tailGlow);
			builder.addVertex(-glowHalfWidth * 0.25f, -0.01f, -1.05f).setColor(tailGlow);

			try (MeshData mesh = builder.buildOrThrow()) {
				return RenderSystem.getDevice().createBuffer(
					() -> "Better Overworld Sky shooting star quad",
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
		float biomeFrequencyMultiplier,
		SkyConfig config
	) {
		if (!config.enableShootingStars || starBrightness <= 0.15f) {
			lastTimeSeconds = timeSeconds;
			return;
		}

		float dt = 0.0f;
		if (lastTimeSeconds >= 0.0) {
			dt = (float) Math.max(0.0, Math.min(0.25, timeSeconds - lastTimeSeconds));
		}
		lastTimeSeconds = timeSeconds;

		int activeCap = Math.min(MAX_POOL, config.maxSimultaneousShootingStars);
		int activeCount = 0;
		for (int i = 0; i < MAX_POOL; i++) {
			Meteor m = pool[i];
			if (m.active) {
				m.age += dt;
				if (m.age >= m.duration) {
					m.active = false;
				} else {
					activeCount++;
				}
			}
		}

		spawnCooldownSeconds -= dt * config.shootingStarFrequency * biomeFrequencyMultiplier;
		if (spawnCooldownSeconds <= 0.0f && activeCount < activeCap) {
			spawnMeteor();
			spawnCooldownSeconds = 9.0f + random.nextFloat() * 13.0f;
			activeCount++;
		}

		if (activeCount == 0) {
			return;
		}

		Matrix4fStack mvStack = RenderSystem.getModelViewStack();
		GpuBuffer indexBuffer = quadIndices.getBuffer(12);

		renderPass.pushDebugGroup(() -> "Better Overworld Sky shooting stars");
		renderPass.setVertexBuffer(0, streakBuffer.slice());
		renderPass.setIndexBuffer(indexBuffer, quadIndices.type());

		for (int i = 0; i < MAX_POOL; i++) {
			Meteor m = pool[i];
			if (!m.active) {
				continue;
			}

			float t = m.age / m.duration;
			float alpha = (t < 0.18f ? (t / 0.18f) : (1.0f - (t - 0.18f) / 0.82f));
			alpha = Mth.clamp(alpha, 0.0f, 1.0f) * starBrightness * m.brightness;
			if (alpha <= 0.005f) {
				continue;
			}

			scratchPos.set(m.startDir).lerp(m.endDir, t).normalize(SKY_RADIUS);
			scratchTangent.set(m.endDir).sub(m.startDir).normalize();
			scratchNormal.set(scratchPos).negate().normalize();
			scratchRight.set(scratchTangent).cross(scratchNormal).normalize();
			scratchTangent.set(scratchNormal).cross(scratchRight).normalize();

			float streakLength = m.length * (0.45f + 0.55f * Mth.sin(t * Mth.PI));

			scratchBasis.identity();
			scratchBasis.m00(scratchRight.x).m01(scratchRight.y).m02(scratchRight.z);
			scratchBasis.m10(scratchNormal.x).m11(scratchNormal.y).m12(scratchNormal.z);
			scratchBasis.m20(scratchTangent.x).m21(scratchTangent.y).m22(scratchTangent.z);
			scratchBasis.m30(scratchPos.x).m31(scratchPos.y).m32(scratchPos.z);
			scratchBasis.scale(1.0f, 1.0f, streakLength);

			mvStack.pushMatrix();
			mvStack.mul(scratchBasis);

			scratchMatrix.set(mvStack);
			scratchColor.set(m.r * alpha, m.g * alpha, m.b * alpha, alpha);
			GpuBufferSlice dynamicSlice = RenderSystem.getDynamicUniforms().writeTransform(scratchMatrix, scratchColor);
			renderPass.setUniform("DynamicTransforms", dynamicSlice);
			renderPass.drawIndexed(12, 1, 0, 0, 0);

			mvStack.popMatrix();
		}

		renderPass.popDebugGroup();
	}

	private void spawnMeteor() {
		Meteor slot = null;
		for (int i = 0; i < MAX_POOL; i++) {
			if (!pool[i].active) {
				slot = pool[i];
				break;
			}
		}
		if (slot == null) {
			return;
		}

		float azimuth = random.nextFloat() * Mth.TWO_PI;
		float elevation = (0.35f + random.nextFloat() * 0.45f) * Mth.HALF_PI;

		float cosEl = Mth.cos(elevation);
		slot.startDir.set(
			Mth.cos(azimuth) * cosEl,
			Mth.sin(elevation),
			Mth.sin(azimuth) * cosEl
		).normalize();

		float arcYaw = azimuth + (random.nextBoolean() ? 1.0f : -1.0f) * (0.28f + random.nextFloat() * 0.25f);
		float arcEl = Math.max(0.14f, elevation - (0.18f + random.nextFloat() * 0.20f));
		float cosEndEl = Mth.cos(arcEl);
		slot.endDir.set(
			Mth.cos(arcYaw) * cosEndEl,
			Mth.sin(arcEl),
			Mth.sin(arcYaw) * cosEndEl
		).normalize();

		slot.age = 0.0f;
		slot.duration = 0.65f + random.nextFloat() * 0.55f;
		slot.length = 6.5f + random.nextFloat() * 6.5f;
		slot.brightness = 0.85f + random.nextFloat() * 0.3f;

		float tintRoll = random.nextFloat();
		if (tintRoll < 0.70f) {
			slot.r = 0.96f;
			slot.g = 0.98f;
			slot.b = 1.0f;
		} else if (tintRoll < 0.88f) {
			slot.r = 0.78f;
			slot.g = 0.95f;
			slot.b = 1.0f;
		} else {
			slot.r = 1.0f;
			slot.g = 0.93f;
			slot.b = 0.80f;
		}
		slot.active = true;
	}

	@Override
	public void close() {
		streakBuffer.close();
	}

	private static final class Meteor {
		final Vector3f startDir = new Vector3f();
		final Vector3f endDir = new Vector3f();
		float age;
		float duration;
		float length;
		float brightness;
		float r = 1.0f;
		float g = 1.0f;
		float b = 1.0f;
		boolean active;
	}
}
