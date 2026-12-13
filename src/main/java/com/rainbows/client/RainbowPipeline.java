package com.rainbows.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jspecify.annotations.Nullable;

/**
 * The rainbow's own render pipeline: coloured, see-through quads, the same as Minecraft's debug quads, but under a
 * name of our own. Shader mods (Iris) decide how to draw each pipeline, and they treat debug quads as solid lit
 * geometry, which breaks the soft edges. With a pipeline of our own we can tell Iris what the rainbow really is.
 */
public final class RainbowPipeline {
	private static final Map<String, RenderPipeline> PIPELINES = new ConcurrentHashMap<>();

	public static final RenderType RAINBOW = RenderType.create("rainbows_rainbow",
		RenderSetup.builder(RainbowPipeline::pipeline).sortOnUpload().createRenderSetup());

	private RainbowPipeline() {
	}

	private static RenderPipeline pipeline(@Nullable OitStage stage) {
		return PIPELINES.computeIfAbsent(stage == null ? "" : stage.name(), k -> {
			RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
				.withBindGroupLayout(BindGroupLayouts.PROJECTION)
				.withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
				.withVertexShader("core/position_color")
				.withFragmentShader("core/position_color")
				.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
				.withPrimitiveTopology(PrimitiveTopology.QUADS)
				.withCull(false);
			RenderPipeline built = RenderPipelines.finishDynamicPipeline(builder, "rainbows_rainbow", true, stage,
				b -> b.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
					.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false)),
				null, null, null, null);
			Iris.assign(built);
			return built;
		});
	}

	/**
	 * Optional Iris support, all by reflection so Iris is never needed. With a shader pack on, the rainbow is drawn
	 * through the pack's lightning program: unlit, see-through and glowing, which is what a rainbow is. It is also
	 * kept out of the shadow pass, so it doesn't cast shadows.
	 */
	static final class Iris {
		private static @Nullable Object api;
		private static @Nullable Method shadowPass, shaderPackInUse;
		private static boolean tried;

		private static @Nullable Object api() {
			if (!tried) {
				tried = true;
				if (FabricLoader.getInstance().isModLoaded("iris")) {
					try {
						Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
						api = apiClass.getMethod("getInstance").invoke(null);
						shadowPass = apiClass.getMethod("isRenderingShadowPass");
						shaderPackInUse = apiClass.getMethod("isShaderPackInUse");
					} catch (Throwable t) {
						RainbowsClient.LOGGER.warn("Couldn't hook into Iris, rainbows may look odd with shaders", t);
						api = null;
					}
				}
			}
			return api;
		}

		/**
		 * Iris skips any pipeline it has no program for, so the rainbow must be given one. The lightning program is
		 * the right fit: it blends colours smoothly across each triangle, isn't lit and keeps transparency. The
		 * "basic" program offered by Iris's public API uses one flat colour per triangle, which breaks every soft
		 * edge into hard spikes, so it is only the fallback for an Iris whose internals have changed.
		 */
		static void assign(RenderPipeline pipeline) {
			Object api = api();
			if (api == null) {
				return;
			}
			try {
				Class<?> keyClass = Class.forName("net.irisshaders.iris.pipeline.programs.ShaderKey");
				@SuppressWarnings({"unchecked", "rawtypes"})
				Object lightning = Enum.valueOf((Class<Enum>) keyClass, "LIGHTNING");
				Class.forName("net.irisshaders.iris.pipeline.IrisPipelines")
					.getMethod("assignPipeline", RenderPipeline.class, keyClass)
					.invoke(null, pipeline, lightning);
				return;
			} catch (Throwable t) {
				RainbowsClient.LOGGER.info("Iris's lightning program isn't reachable, using its basic one", t);
			}
			try {
				Class<?> program = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
				@SuppressWarnings({"unchecked", "rawtypes"})
				Object basic = Enum.valueOf((Class<Enum>) program, "BASIC");
				api.getClass().getMethod("assignPipeline", RenderPipeline.class, program).invoke(api, pipeline, basic);
			} catch (Throwable t) {
				RainbowsClient.LOGGER.warn("Couldn't register the rainbow with Iris", t);
			}
		}

		/** True when an Iris shader pack is in use. */
		static boolean shadersOn() {
			Object api = api();
			if (api == null || shaderPackInUse == null) {
				return false;
			}
			try {
				return (boolean) shaderPackInUse.invoke(api);
			} catch (Throwable t) {
				return false;
			}
		}

		/** True while Iris draws the shadow map, when the rainbow should not be drawn. */
		static boolean inShadowPass() {
			Object api = api();
			if (api == null || shadowPass == null) {
				return false;
			}
			try {
				return (boolean) shadowPass.invoke(api);
			} catch (Throwable t) {
				return false;
			}
		}
	}
}
