package com.betteroverworldsky.render;

import com.betteroverworldsky.BetterOverworldSkyClient;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

public final class SkyPipelines {
	public static RenderPipeline SKY_ADDITIVE_QUADS;
	public static RenderPipeline SKY_ADDITIVE_TRIANGLES;

	private SkyPipelines() {
	}

	public static void register() {
		if (SKY_ADDITIVE_QUADS == null) {
			SKY_ADDITIVE_QUADS = RenderPipelines.register(
				RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
					.withBindGroupLayout(BindGroupLayouts.PROJECTION)
					.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
					.withLocation(Identifier.fromNamespaceAndPath(BetterOverworldSkyClient.MOD_ID, "pipeline/sky_additive_quads"))
					.withVertexShader("core/position_color")
					.withFragmentShader("core/position_color")
					.withColorTargetState(new ColorTargetState(BlendFunction.OVERLAY))
					.withCull(false)
					.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
					.withPrimitiveTopology(PrimitiveTopology.QUADS)
					.build()
			);
		}
		if (SKY_ADDITIVE_TRIANGLES == null) {
			SKY_ADDITIVE_TRIANGLES = RenderPipelines.register(
				RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
					.withBindGroupLayout(BindGroupLayouts.PROJECTION)
					.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
					.withLocation(Identifier.fromNamespaceAndPath(BetterOverworldSkyClient.MOD_ID, "pipeline/sky_additive_triangles"))
					.withVertexShader("core/position_color")
					.withFragmentShader("core/position_color")
					.withColorTargetState(new ColorTargetState(BlendFunction.OVERLAY))
					.withCull(false)
					.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
					.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
					.build()
			);
		}
	}
}
