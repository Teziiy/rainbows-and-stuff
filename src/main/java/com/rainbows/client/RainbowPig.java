package com.rainbows.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.animal.pig.PigModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/**
 * The leprechaun pig: the real Minecraft pig model and texture, wearing a blocky green leprechaun top hat.
 */
final class RainbowPig {
	private static final Identifier PIG_TEXTURE = Identifier.withDefaultNamespace("textures/entity/pig/pig_temperate.png");
	private static final Identifier HAT_TEXTURE = Identifier.fromNamespaceAndPath("rainbows", "textures/entity/leprechaun_hat.png");
	private static final int FULL_BRIGHT = 15728880;

	private static WavingPigModel pig;
	private static HatModel hat;

	private RainbowPig() {
	}

	/** Everything the pig model needs for one frame. */
	static final class State extends LivingEntityRenderState {
		/** Below zero: not waving. Otherwise drives the waving front trotter. */
		float wavePhase = -1f;
	}

	/**
	 * Draws the pig with its feet at {@code feet} (camera-relative), turned by {@code rotation} (local +Z = the way it
	 * faces, +Y = up), {@code size} blocks per model block.
	 */
	static void submit(SubmitNodeCollector collector, float[] feet, Quaternionf rotation, float size, State state, float alpha) {
		if (alpha <= 0.01f) {
			return;
		}
		ensureModels();
		PoseStack poseStack = new PoseStack();
		poseStack.translate(feet[0], feet[1], feet[2]);
		poseStack.rotate(rotation);
		poseStack.scale(size, size, size);
		// Same conversion vanilla uses for living entities: model space is upside down and faces -Z.
		poseStack.translate(0f, 1.501f, 0f);
		poseStack.rotate(new Quaternionf().rotationX(Mth.PI));

		int colour = ((int) (Math.clamp(alpha, 0f, 1f) * 255) << 24) | 0xFFFFFF;
		collector.submitModel(pig, state, poseStack, RenderTypes.entityTranslucent(PIG_TEXTURE), FULL_BRIGHT,
				OverlayTexture.NO_OVERLAY, colour, null, 0);
		collector.submitModel(hat, state, poseStack, RenderTypes.entityTranslucent(HAT_TEXTURE), FULL_BRIGHT,
				OverlayTexture.NO_OVERLAY, colour, null, 0);
	}

	private static void ensureModels() {
		if (pig == null) {
			pig = new WavingPigModel(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PIG));
			hat = new HatModel(HatModel.createLayer().bakeRoot());
		}
	}

	/** The vanilla pig, but able to lift a front trotter and wave it. */
	private static final class WavingPigModel extends PigModel {
		WavingPigModel(ModelPart root) {
			super(root);
		}

		@Override
		public void setupAnim(LivingEntityRenderState state) {
			super.setupAnim(state);
			if (state instanceof State s && s.wavePhase >= 0f) {
				// Raise the front-right trotter up and forward, and swing it side to side.
				rightFrontLeg.xRot = -2.1f;
				rightFrontLeg.zRot = 0.35f + Mth.sin(s.wavePhase) * 0.45f;
				// A happy little head tilt in time with the wave.
				head.zRot = Mth.sin(s.wavePhase) * 0.12f;
			}
		}
	}

	/** A Minecraft-style leprechaun top hat that sits on the pig's head (same pivot as the head). */
	private static final class HatModel extends Model<LivingEntityRenderState> {
		private final ModelPart crown;

		HatModel(ModelPart root) {
			super(root, RenderTypes::entityTranslucent);
			this.crown = root.getChild("hat");
		}

		@Override
		public void setupAnim(LivingEntityRenderState state) {
			super.setupAnim(state);
			if (state instanceof State s && s.wavePhase >= 0f) {
				crown.zRot = Mth.sin(s.wavePhase) * 0.12f;
			}
		}

		static LayerDefinition createLayer() {
			MeshDefinition mesh = new MeshDefinition();
			PartDefinition root = mesh.getRoot();
			// The pig's head pivots at (0, 12, -6) and spans y -4..4, z -8..0 around that point.
			root.addOrReplaceChild("hat", CubeListBuilder.create()
							.texOffs(0, 0).addBox(-5.5f, -5f, -9.5f, 11f, 1f, 11f)
							.texOffs(0, 12).addBox(-3.5f, -11f, -7.5f, 7f, 6f, 7f)
							.texOffs(0, 26).addBox(-3.5f, -7f, -7.5f, 7f, 2f, 7f, new CubeDeformation(0.15f))
							.texOffs(32, 26).addBox(-1.5f, -7.1f, -7.9f, 3f, 2f, 1f, new CubeDeformation(0.1f)),
					PartPose.offsetAndRotation(0f, 12f, -6f, 0f, 0f, 0f));
			return LayerDefinition.create(mesh, 64, 64);
		}
	}
}
