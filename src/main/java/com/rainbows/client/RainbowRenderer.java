package com.rainbows.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Draws the rainbow, its clouds, its twinkles and (rarely) a leprechaun pig, all as smooth vertex-coloured geometry
 * (no textures, so nothing is pixelated).
 *
 * The bows follow real rainbow optics: rings of fixed angular size centred on the antisolar point (directly opposite
 * the sun), so like a real rainbow they travel with the viewer and can never be reached. Everything is drawn as part
 * of the sky, beyond all loaded terrain, so hills and trees pass in front of it.
 */
public final class RainbowRenderer {
	// Tessellation: chosen so curves stay perfectly smooth on screen while keeping the vertex count low.
	private static final int ARC_SEGMENTS = 160;
	private static final int BAND_STRIPS = 14;
	private static final int PUFF_SEGMENTS = 16;
	private static final int SPARKLE_SEGMENTS = 12;

	/** Precomputed unit circles, so puffs and glints need no trig per frame. */
	private static final float[] PUFF_COS = new float[PUFF_SEGMENTS + 1], PUFF_SIN = new float[PUFF_SEGMENTS + 1];
	private static final float[] SPARKLE_COS = new float[SPARKLE_SEGMENTS + 1], SPARKLE_SIN = new float[SPARKLE_SEGMENTS + 1];

	static {
		for (int i = 0; i <= PUFF_SEGMENTS; i++) {
			PUFF_COS[i] = (float) Math.cos(i * Math.PI * 2 / PUFF_SEGMENTS);
			PUFF_SIN[i] = (float) Math.sin(i * Math.PI * 2 / PUFF_SEGMENTS);
		}
		for (int i = 0; i <= SPARKLE_SEGMENTS; i++) {
			SPARKLE_COS[i] = (float) Math.cos(i * Math.PI * 2 / SPARKLE_SEGMENTS);
			SPARKLE_SIN[i] = (float) Math.sin(i * Math.PI * 2 / SPARKLE_SEGMENTS);
		}
	}

	/** Scratch buffers reused every frame (everything here runs on the render thread). */
	private static final float[] PUFF_INNER = new float[(PUFF_SEGMENTS + 1) * 3], PUFF_OUTER = new float[(PUFF_SEGMENTS + 1) * 3];
	private static final float[] SCRATCH_A = new float[64 * 3], SCRATCH_B = new float[64 * 3];
	/** Where the sea is this frame, for checking that a reflected point really lies on open water. */
	private static ClientLevel reflectLevel;
	private static double reflectCamX, reflectCamZ;
	private static int reflectWaterY;
	private static final BlockPos.MutableBlockPos WATER_CHECK = new BlockPos.MutableBlockPos();

	/** True if the sea-level block at this spot is water with open air above it (not land, not covered). */
	private static boolean openWaterAt(float dx, float dz) {
		int x = Mth.floor(reflectCamX + dx), z = Mth.floor(reflectCamZ + dz);
		WATER_CHECK.set(x, reflectWaterY, z);
		if (!reflectLevel.getFluidState(WATER_CHECK).is(FluidTags.WATER)) {
			return false;
		}
		WATER_CHECK.setY(reflectWaterY + 1);
		return reflectLevel.getBlockState(WATER_CHECK).isAir();
	}

	private static final float[] REFLECT_A = new float[64], REFLECT_B = new float[64];
	private static final float[] PUFF_INNER_COL = new float[PUFF_SEGMENTS + 1], PUFF_OUTER_COL = new float[PUFF_SEGMENTS + 1];

	/** Ring layouts and colours depend only on the rainbow, so they are built once per rainbow, not per frame. */
	private static Rainbow cachedFor;
	private static RingSet primaryRings, darkRings, secondRings;
	/** Whether an Iris shader pack is drawing this frame. */
	private static boolean shaders;

	/** The rainbow is placed as if the sun were between these heights, so /rainbow works at any time of day. */
	private static final double MIN_EFFECTIVE_SUN = Math.toRadians(3);
	private static final double MAX_EFFECTIVE_SUN = Math.toRadians(42);

	/** How tall the leprechaun pig is on screen (radians across the sky). */
	private static final float PIG_SIZE = 0.085f;

	/** Rainbow colours from violet to red. */
	private static final float[][] SPECTRUM = {
			{0.55f, 0.30f, 0.95f},
			{0.32f, 0.38f, 1.00f},
			{0.20f, 0.70f, 1.00f},
			{0.25f, 0.92f, 0.45f},
			{0.85f, 0.95f, 0.25f},
			{1.00f, 0.80f, 0.20f},
			{1.00f, 0.52f, 0.15f},
			{0.97f, 0.22f, 0.22f},
	};

	/** Latest real sun direction, and the direction the rainbow is placed from (sun held within a usable range). */
	private static final Vector3f SUN = new Vector3f(0, 1, 0);
	private static final Vector3f EFFECTIVE_SUN = new Vector3f(0, 1, 0);
	private static boolean sunKnown;

	private RainbowRenderer() {
	}

	/** Real sun height above the horizon in degrees, or NaN if the sky hasn't been drawn yet. */
	public static double sunElevationDegrees() {
		return sunKnown ? Math.toDegrees(Math.asin(Math.clamp(SUN.y, -1f, 1f))) : Double.NaN;
	}

	/**
	 * Unit direction (from the eye) of a point on the current rainbow: {@code u} from 0 (cloud A) to 1 (far end),
	 * {@code widthOffset} in band half-widths from the middle of the band. Null if there's no rainbow. Used by the
	 * automated gallery capture to aim the camera.
	 */
	public static Vector3f arcDirection(float u, double widthOffset) {
		Rainbow rainbow = RainbowManager.active();
		if (rainbow == null) {
			return null;
		}
		updateEffectiveSun();
		Vector3f anti = new Vector3f(EFFECTIVE_SUN).negate();
		Vector3f up = new Vector3f(0, 1, 0).sub(new Vector3f(anti).mul(anti.y));
		if (up.lengthSquared() < 1e-6f) {
			return null;
		}
		up.normalize();
		Vector3f right = new Vector3f(anti).cross(up).normalize();
		Bow bow = new Bow(anti, up, right, rainbow.direction, 1f);
		double angle = rainbow.angle + widthOffset * rainbow.halfWidth;
		double phi0 = bow.footPhi(angle);
		if (Double.isNaN(phi0)) {
			return null;
		}
		float[] out = new float[3];
		bow.point(bow.phi(phi0, u * rainbow.span), angle, out, 0);
		return new Vector3f(out[0], out[1], out[2]).normalize();
	}

	/** Forget cached layouts (settings changed). */
	public static void invalidate() {
		cachedFor = null;
	}

	/** Compass word for where a rainbow appears (opposite the sun). */
	public static String rainbowCompassDirection() {
		float x = -SUN.x;
		float z = -SUN.z;
		if (Math.abs(x) >= Math.abs(z)) {
			return x > 0 ? "east" : "west";
		}
		return z > 0 ? "south" : "north";
	}

	public static void submit(LevelSubmitContext ctx) {
		Minecraft mc = Minecraft.getInstance();
		ClientLevel level = mc.level;
		if (level == null || !level.dimension().equals(Level.OVERWORLD) || RainbowPipeline.Iris.inShadowPass()) {
			return;
		}

		// Exactly how vanilla places the sun: rotate (0, 1, 0) by the sun angle about X, then -90 degrees about Y.
		float sunAngle = ctx.levelState().skyRenderState.sunAngle;
		new Quaternionf().rotationY((float) (-Math.PI / 2)).rotateX(sunAngle).transform(SUN.set(0, 1, 0));
		sunKnown = true;

		Rainbow rainbow = RainbowManager.active();
		if (rainbow == null) {
			return;
		}
		RainbowsConfig config = RainbowsConfig.get();
		updateEffectiveSun();

		CameraRenderState camera = ctx.levelState().cameraRenderState;
		Vector3f anti = new Vector3f(EFFECTIVE_SUN).negate();
		boolean visible = onScreen(rainbow, anti, camera);

		// Reflection on the sea: only near open water, with the eye a little above it, and only if it's in view.
		float reflectPlane = Float.NaN;
		float reflectReach = 0f;
		if (config.reflections && RainbowManager.waterNearby() && camera.pos != null) {
			float plane = (float) (level.getSeaLevel() - 0.09 - camera.pos.y);
			if (plane < -0.3f && plane > -48f && onScreen(rainbow, new Vector3f(anti.x, -anti.y, anti.z), camera)) {
				reflectPlane = plane;
				reflectLevel = level;
				reflectCamX = camera.pos.x;
				reflectCamZ = camera.pos.z;
				reflectWaterY = level.getSeaLevel() - 1;
				reflectReach = mc.options.getEffectiveRenderDistance() * 16f * 0.8f;
			}
		}
		if (!visible && Float.isNaN(reflectPlane)) {
			// Looking the other way: nothing to build or sort this frame.
			return;
		}
		if (cachedFor != rainbow) {
			buildRings(rainbow);
		}

		float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		float rain = level.getRainLevel(partial);
		float light = 0.22f + 0.78f * daylight();

		// The far plane is 4x the render distance; terrain never reaches past ~1.5x. Sit comfortably between.
		float skyDistance = Math.max(camera.depthFar * 0.75f, 96f);
		Frame frame = new Frame(
				rainbow,
				rainbow.age(partial),
				anti,
				new Quaternionf(camera.orientation),
				skyDistance,
				light * rainbow.vividness * (float) config.brightness,
				daylight(),
				rain,
				visible,
				reflectPlane,
				reflectReach
		);

		shaders = RainbowPipeline.Iris.shadersOn();
		ctx.submitNodeCollector().submitCustomGeometry(new PoseStack(), RainbowPipeline.RAINBOW, frame::draw);
		if (rainbow.pig && visible) {
			frame.submitPig(ctx.submitNodeCollector());
		}
	}

	private static float smoothstep(float x) {
		x = Math.clamp(x, 0f, 1f);
		return x * x * (3f - 2f * x);
	}

	/**
	 * Cheap visibility test. The rainbow (plus its clouds and pig) lives in a ring of the sky around the antisolar
	 * point; if that ring can't overlap the camera's view cone, skip it entirely.
	 */
	private static boolean onScreen(Rainbow rainbow, Vector3f anti, CameraRenderState camera) {
		if (camera.projectionMatrix == null || camera.orientation == null) {
			return true;
		}
		// Absolute values: some graphics backends flip an axis in the projection.
		float m00 = Math.abs(camera.projectionMatrix.m00()), m11 = Math.abs(camera.projectionMatrix.m11());
		if (!(m00 > 0f) || !(m11 > 0f)) {
			return true;
		}
		double tx = 1.0 / m00, ty = 1.0 / m11;
		double viewRadius = Math.atan(Math.sqrt(tx * tx + ty * ty));
		Vector3f forward = new Vector3f(0, 0, -1).rotate(camera.orientation);
		double d = Math.acos(Math.clamp(forward.dot(anti), -1f, 1f));
		double margin = 0.25;
		double inner = rainbow.angle * 0.65 - margin;
		double outer = (rainbow.secondBow ? rainbow.angle * 1.24 + rainbow.halfWidth * 1.45 : rainbow.angle + rainbow.halfWidth) + margin;
		return d - viewRadius <= outer && d + viewRadius >= inner;
	}

	/** Builds the ring layouts (angles, colours, and their sines/cosines) for a newly appeared rainbow. */
	private static void buildRings(Rainbow rainbow) {
		cachedFor = rainbow;
		float endFade = rainbow.hasCloudB ? 0.035f : 0.2f;

		float[][] palette = SPECTRUM;
		// Primary: the soft bright glow that fills the inside of a real rainbow, then the coloured band itself.
		double scale = rainbow.halfWidth / Math.toRadians(1.1);
		double[] washInset = {13.5, 8.5, 4.5, 2.1, 1.2};
		float[] washAlpha = {0f, 0.025f, 0.06f, 0.09f, 0.10f};
		int washRings = washInset.length;
		double[] angles = new double[washRings + BAND_STRIPS + 1];
		float[][] col = new float[angles.length][];
		for (int i = 0; i < washRings; i++) {
			angles[i] = rainbow.angle - Math.toRadians(washInset[i] * scale);
			col[i] = new float[] {0.93f, 0.92f, 1f, washAlpha[i]};
		}
		for (int i = 0; i <= BAND_STRIPS; i++) {
			float s = -1.15f + 2.3f * i / BAND_STRIPS;
			angles[washRings + i] = rainbow.angle + s * rainbow.halfWidth;
			col[washRings + i] = Frame.bandColour(palette, s, false, 0.72f);
		}
		// Let the innermost coloured edge melt into the wash instead of a hard step.
		col[washRings][3] = Math.max(col[washRings][3], 0.10f);
		primaryRings = new RingSet(angles, col, 0.035f, endFade);

		if (!rainbow.secondBow) {
			darkRings = null;
			secondRings = null;
			return;
		}
		// A fainter second bow with reversed colours, and the slightly darker sky between (Alexander's dark band).
		double secondAngle = rainbow.angle * 1.24;
		double secondHalf = rainbow.halfWidth * 1.45;
		double in = rainbow.angle + rainbow.halfWidth * 0.9;
		double out = secondAngle - secondHalf * 0.9;
		double[] darkAngles = {in, in + (out - in) * 0.15, in + (out - in) * 0.85, out};
		float[] darkAlpha = {0f, 0.06f, 0.06f, 0f};
		float[][] darkCol = new float[darkAngles.length][];
		for (int i = 0; i < darkAngles.length; i++) {
			darkCol[i] = new float[] {0.05f, 0.06f, 0.12f, darkAlpha[i]};
		}
		darkRings = new RingSet(darkAngles, darkCol, 0.08f, Math.max(endFade, 0.08f));

		double[] secAngles = new double[BAND_STRIPS + 1];
		float[][] secCol = new float[secAngles.length][];
		for (int i = 0; i <= BAND_STRIPS; i++) {
			float s = -1.15f + 2.3f * i / BAND_STRIPS;
			secAngles[i] = secondAngle + s * secondHalf;
			secCol[i] = Frame.bandColour(palette, s, true, 0.72f * 0.36f);
		}
		secondRings = new RingSet(secAngles, secCol, 0.12f, Math.max(endFade, 0.12f));
	}

	/** A set of concentric rings: their angles from the antisolar point, colours, and precomputed sin/cos. */
	private record RingSet(double[] angles, float[][] col, double[] cosA, double[] sinA, float startFade, float endFade) {
		RingSet(double[] angles, float[][] col, float startFade, float endFade) {
			this(angles, col, cosOf(angles), sinOf(angles), startFade, endFade);
		}

		private static double[] cosOf(double[] a) {
			double[] r = new double[a.length];
			for (int i = 0; i < a.length; i++) {
				r[i] = Math.cos(a[i]);
			}
			return r;
		}

		private static double[] sinOf(double[] a) {
			double[] r = new double[a.length];
			for (int i = 0; i < a.length; i++) {
				r[i] = Math.sin(a[i]);
			}
			return r;
		}
	}

	/**
	 * Same compass direction as the real sun, but its height held between a low morning sun and ~42 degrees, so a
	 * rainbow can be shown whenever it's summoned.
	 */
	private static void updateEffectiveSun() {
		float hx = SUN.x, hz = SUN.z, hy = SUN.y;
		float len = (float) Math.sqrt(hx * hx + hz * hz);
		if (len < 1e-4f) {
			hx = 1f;
			hz = 0f;
			len = 1f;
		}
		double elevation = Math.clamp(Math.asin(Math.clamp(hy, -1f, 1f)), MIN_EFFECTIVE_SUN, MAX_EFFECTIVE_SUN);
		float c = (float) Math.cos(elevation);
		EFFECTIVE_SUN.set(hx / len * c, (float) Math.sin(elevation), hz / len * c);
	}

	/** 0 when the sun is down, 1 in good sunlight, with soft transitions at dawn and dusk. */
	private static float daylight() {
		float x = Math.clamp((SUN.y + 0.05f) / 0.2f, 0f, 1f);
		return x * x * (3f - 2f * x);
	}

	/** Everything needed to draw one frame, captured when submitted. */
	/**
	 * Everything needed to draw one frame. {@code light} is the overall band strength (daylight, weather
	 * and the brightness setting); {@code reflectPlane} is the sea surface height relative to the eye, or NaN.
	 */
	private record Frame(Rainbow rainbow, float t, Vector3f anti, Quaternionf orientation, float sky, float light,
						 float daylight, float rain, boolean visible, float reflectPlane, float reflectReach) {

		/** Basis around the antisolar point A: U points "up" across the sky, R points sideways (always horizontal). */
		Bow makeBow() {
			Vector3f worldUp = new Vector3f(0, 1, 0);
			Vector3f u = new Vector3f(worldUp).sub(new Vector3f(anti).mul(anti.dot(worldUp)));
			if (u.lengthSquared() < 1e-6f) {
				return null;
			}
			u.normalize();
			Vector3f r = new Vector3f(anti).cross(u).normalize();
			return new Bow(anti, u, r, rainbow.direction, sky);
		}

		void draw(PoseStack.Pose pose, VertexConsumer vc) {
			Bow bow = makeBow();
			if (bow == null) {
				return;
			}

			Vector3f camRight = new Vector3f(1, 0, 0).rotate(orientation);
			Vector3f camUp = new Vector3f(0, 1, 0).rotate(orientation);

			float[] range = rainbow.visibleRange(t);
			float intensity = rainbow.bandIntensity(t) * light * (1f - 0.15f * rain);
			RainbowsConfig config = RainbowsConfig.get();
			boolean bands = range[1] - range[0] > 0.001f && intensity > 0.002f;

			if (bands && !Float.isNaN(reflectPlane)) {
				// Mirrored in the sea: a cheaper, fainter copy of the main bow laid on the water's surface.
				drawRings(pose, vc, bow, primaryRings, range, intensity, 2, reflectPlane, reflectReach);
			}
			if (!visible) {
				return;
			}
			if (bands) {
				drawRings(pose, vc, bow, primaryRings, range, intensity, 1, Float.NaN, 0f);
				if (darkRings != null) {
					// Shader packs draw a dark see-through colour as a solid grey sheet (see RainbowPipeline), and
					// they shade the sky themselves anyway, so the faint dark band is left out with shaders on.
					if (!shaders) {
						drawRings(pose, vc, bow, darkRings, range, intensity, 1, Float.NaN, 0f);
					}
					drawRings(pose, vc, bow, secondRings, range, intensity, 1, Float.NaN, 0f);
				}
				if (config.sparkles && rainbow.sparkles != null) {
					drawSparkles(pose, vc, bow, range, intensity, camRight, camUp);
				}
			}
			if (rainbow.pig && config.pigTrail) {
				drawPigTrail(pose, vc, bow, camRight, camUp);
			}
			drawCloud(pose, vc, bow, rainbow.cloudA, rainbow.cloudPresence(t, true), 0f, camRight, camUp);
			if (rainbow.hasCloudB) {
				drawCloud(pose, vc, bow, rainbow.cloudB, rainbow.cloudPresence(t, false), 1f, camRight, camUp);
			}
		}

		private float[][] palette() {
			return SPECTRUM;
		}

		/** How quickly the arc melts into the far end: into a cloud, or (one-cloud rainbows) slowly into the haze. */
		private float endFade() {
			return rainbow.hasCloudB ? 0.035f : 0.2f;
		}

		// ---------------------------------------------------------------- bows

		/**
		 * Draws concentric strips between consecutive rings, each running between its own two feet. Only the part of
		 * the arc that is currently visible is built, and positions around each ring are stepped with a rotation
		 * recurrence instead of calling sin/cos for every vertex.
		 */
		private void drawRings(PoseStack.Pose pose, VertexConsumer vc, Bow bow, RingSet rs, float[] range, float intensity,
							   int stride, float plane, float reach) {
			int n = rs.angles().length;
			int segFrom = Math.max(0, (int) Math.floor(range[0] * ARC_SEGMENTS) - stride);
			segFrom -= segFrom % stride;
			int segTo = Math.min(ARC_SEGMENTS, (int) Math.ceil(range[1] * ARC_SEGMENTS) + stride);
			segTo = Math.min(ARC_SEGMENTS, (segTo + stride - 1) / stride * stride);
			boolean reflect = !Float.isNaN(plane);
			if (segTo <= segFrom) {
				return;
			}

			boolean[] valid = new boolean[n];
			double[] cp = new double[n], sp = new double[n], cd = new double[n], sd = new double[n];
			for (int i = 0; i < n; i++) {
				double phi0 = bow.footPhi(rs.angles()[i]);
				if (Double.isNaN(phi0)) {
					continue;
				}
				valid[i] = true;
				double step = (Math.PI - 2 * phi0) * rainbow.span * stride / ARC_SEGMENTS;
				double start = phi0;
				if (bow.direction() < 0) {
					start = Math.PI - phi0;
					step = -step;
				}
				double phi = start + step * (segFrom / stride);
				cp[i] = Math.cos(phi);
				sp[i] = Math.sin(phi);
				cd[i] = Math.cos(step);
				sd[i] = Math.sin(step);
			}

			float[] prev = SCRATCH_A.length >= n * 3 ? SCRATCH_A : new float[n * 3];
			float[] ring = SCRATCH_B.length >= n * 3 ? SCRATCH_B : new float[n * 3];
			float[] prevF = REFLECT_A.length >= n ? REFLECT_A : new float[n];
			float[] ringF = REFLECT_B.length >= n ? REFLECT_B : new float[n];
			float prevA = 0;
			boolean havePrev = false;
			for (int seg = segFrom; seg <= segTo; seg += stride) {
				float uu = (float) seg / ARC_SEGMENTS;
				float a = arcFade(uu, range[0], range[1], rs.startFade(), rs.endFade()) * intensity;
				for (int i = 0; i < n; i++) {
					if (valid[i]) {
						bow.pointCS(cp[i], sp[i], rs.cosA()[i], rs.sinA()[i], ring, i * 3);
						ringF[i] = reflect ? reflectOntoWater(ring, i * 3, plane, reach) : 1f;
						// Rotate one step further around the ring.
						double c = cp[i] * cd[i] - sp[i] * sd[i];
						sp[i] = sp[i] * cd[i] + cp[i] * sd[i];
						cp[i] = c;
					}
				}
				if (havePrev && (a > 0.001f || prevA > 0.001f)) {
					float[][] col = rs.col();
					for (int i = 0; i < n - 1; i++) {
						if (!valid[i] || !valid[i + 1]) {
							continue;
						}
						vertex(vc, pose, prev, i, col[i], prevA * prevF[i]);
						vertex(vc, pose, prev, i + 1, col[i + 1], prevA * prevF[i + 1]);
						vertex(vc, pose, ring, i + 1, col[i + 1], a * ringF[i + 1]);
						vertex(vc, pose, ring, i, col[i], a * ringF[i]);
					}
				}
				float[] swap = prev;
				prev = ring;
				ring = swap;
				swap = prevF;
				prevF = ringF;
				ringF = swap;
				prevA = a;
				havePrev = true;
			}
		}

		private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float[] ring, int i, float[] c, float fade) {
			vc.addVertex(pose, ring[i * 3], ring[i * 3 + 1], ring[i * 3 + 2])
					.setColor(c[0], c[1], c[2], Math.min(c[3] * fade, 1f));
		}

		/**
		 * Turns a sky point into its mirror image on a flat sea: flip it below the horizon, then slide it along the
		 * line of sight until it touches the water. Returns how strongly it shows there (fading with distance).
		 */
		private static float reflectOntoWater(float[] p, int o, float plane, float reach) {
			float x = p[o], y = -p[o + 1], z = p[o + 2];
			if (y > -1e-3f) {
				return 0f;
			}
			float k = plane / y;
			p[o] = x * k;
			p[o + 1] = plane;
			p[o + 2] = z * k;
			float distance = (float) Math.sqrt(p[o] * p[o] + plane * plane + p[o + 2] * p[o + 2]);
			if (distance > reach * 1.2f) {
				// Keep far points finite; they're invisible anyway.
				float s = reach * 1.2f / distance;
				p[o] *= s;
				p[o + 2] *= s;
				return 0f;
			}
			// Water reflects more at shallow angles (looking out towards the horizon) than straight down.
			// Only on real open water: never over land, sand, or anything sitting on the water.
			if (!openWaterAt(p[o], p[o + 2])) {
				return 0f;
			}
			float grazing = 1f - Math.abs(plane) / distance;
			float strength = 0.22f + 0.33f * grazing * grazing;
			return strength * (1f - smoothstep((distance - reach * 0.6f) / (reach * 0.4f)));
		}

		/** Opacity along the arc at u: soft growing/retracting ends, and a soft melt into each end. */
		private static float arcFade(float u, float start, float end, float startFoot, float endFoot) {
			float fade = 0.07f;
			return smooth((u - start) / fade + (start <= 0f ? 1f : 0f))
					* smooth((end - u) / fade + (end >= 1f ? 1f : 0f))
					* smooth(u / startFoot) * smooth((1f - u) / endFoot);
		}

		/**
		 * Colour + opacity at position s across a band (-1 inner edge, +1 outer edge). The primary bow runs from the
		 * first palette colour inside to the last outside; the secondary bow is the other way round.
		 */
		static float[] bandColour(float[][] palette, float s, boolean reversed, float peakAlpha) {
			float[] out = new float[4];
			float k = reversed ? -s : s;
			float w = Math.clamp((k + 1f) / 2f, 0f, 1f) * (palette.length - 1);
			int i = Math.min((int) w, palette.length - 2);
			float f = w - i;
			f = f * f * (3f - 2f * f);
			for (int c = 0; c < 3; c++) {
				out[c] = Mth.lerp(f, palette[i][c], palette[i + 1][c]);
			}
			// Full in the middle, feathered at both edges.
			float edge = Math.abs(s);
			float alpha = edge <= 0.6f ? 1f : (float) Math.pow(Math.cos(Math.clamp((edge - 0.6f) / 0.55f, 0f, 1f) * Math.PI / 2), 1.4);
			out[3] = peakAlpha * alpha;
			return out;
		}

		/** A point in the middle of the primary band at arc position u (0..1 of the drawn arc), or false if hidden. */
		private boolean bandPoint(Bow bow, float u, double angle, float[] out) {
			double phi0 = bow.footPhi(angle);
			if (Double.isNaN(phi0)) {
				return false;
			}
			bow.point(bow.phi(phi0, u * rainbow.span), angle, out, 0);
			return true;
		}

		// ---------------------------------------------------------------- twinkles

		private void drawSparkles(PoseStack.Pose pose, VertexConsumer vc, Bow bow, float[] range, float intensity,
								  Vector3f right, Vector3f up) {
			Rainbow.Sparkles sp = rainbow.sparkles;
			float[] c = new float[3];
			float baseSize = (float) (rainbow.halfWidth * sky) * 0.5f;

			for (int i = 0; i < sp.u.length; i++) {
				float glint = sp.glint(i, t);
				if (glint <= 0.001f) {
					continue;
				}
				float a = glint * arcFade(sp.u[i], range[0], range[1], 0.035f, endFade()) * intensity;
				if (a <= 0.002f) {
					continue;
				}
				if (!bandPoint(bow, sp.u[i], rainbow.angle + sp.s[i] * rainbow.halfWidth, c)) {
					continue;
				}
				// Nudge towards the viewer so the glint always draws on top of the band.
				c[0] *= 0.997f;
				c[1] *= 0.997f;
				c[2] *= 0.997f;

				// Mostly white light, faintly tinted by the colour of the band underneath.
				float[] tint = bandColour(palette(), sp.s[i], false, 1f);
				float mix = 0.7f;
				float r = Mth.lerp(mix, tint[0], 1f);
				float g = Mth.lerp(mix, tint[1], 1f);
				float b = Mth.lerp(mix, tint[2], 1f);

				float size = baseSize * sp.size[i] * (0.55f + 0.45f * glint);
				glow(pose, vc, c, size, right, up, r, g, b, a * 0.9f);
				// A delicate four-pointed star, slowly turning.
				float spin = t * 0.01f + sp.phase[i];
				star(pose, vc, c, size * 2.6f, size * 0.13f, spin, right, up, r, g, b, a);
			}
		}

		/** Soft round glow: bright centre fading to nothing at the edge. */
		private static void glow(PoseStack.Pose pose, VertexConsumer vc, float[] c, float size, Vector3f right, Vector3f up,
								 float r, float g, float b, float a) {
			for (int i = 0; i < SPARKLE_SEGMENTS; i++) {
				float x0 = SPARKLE_COS[i] * size, y0 = SPARKLE_SIN[i] * size;
				float x1 = SPARKLE_COS[i + 1] * size, y1 = SPARKLE_SIN[i + 1] * size;
				vc.addVertex(pose, c[0], c[1], c[2]).setColor(r, g, b, a);
				vc.addVertex(pose, c[0] + right.x * x0 + up.x * y0, c[1] + right.y * x0 + up.y * y0, c[2] + right.z * x0 + up.z * y0).setColor(r, g, b, 0f);
				vc.addVertex(pose, c[0] + right.x * x1 + up.x * y1, c[1] + right.y * x1 + up.y * y1, c[2] + right.z * x1 + up.z * y1).setColor(r, g, b, 0f);
				vc.addVertex(pose, c[0], c[1], c[2]).setColor(r, g, b, a);
			}
		}

		/** Four thin tapering rays. */
		private static void star(PoseStack.Pose pose, VertexConsumer vc, float[] c, float length, float width, float spin,
								 Vector3f right, Vector3f up, float r, float g, float b, float a) {
			for (int k = 0; k < 4; k++) {
				double ang = spin + k * Math.PI / 2;
				float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
				float px = -dy, py = dx;
				float tipX = dx * length, tipY = dy * length;
				float s1x = px * width, s1y = py * width;
				vc.addVertex(pose, c[0], c[1], c[2]).setColor(r, g, b, a);
				vc.addVertex(pose, c[0] + right.x * s1x + up.x * s1y, c[1] + right.y * s1x + up.y * s1y, c[2] + right.z * s1x + up.z * s1y).setColor(r, g, b, a * 0.6f);
				vc.addVertex(pose, c[0] + right.x * tipX + up.x * tipY, c[1] + right.y * tipX + up.y * tipY, c[2] + right.z * tipX + up.z * tipY).setColor(r, g, b, 0f);
				vc.addVertex(pose, c[0] - right.x * s1x - up.x * s1y, c[1] - right.y * s1x - up.y * s1y, c[2] - right.z * s1x - up.z * s1y).setColor(r, g, b, a * 0.6f);
			}
		}

		// ---------------------------------------------------------------- clouds

		/** Camera-relative direction (unit length) of the middle of a cloud: 0 = cloud A, 1 = cloud B. */
		private Vector3f cloudDirection(Bow bow, float end) {
			float[] foot = new float[3];
			if (!bandPoint(bow, end, rainbow.angle, foot)) {
				return null;
			}
			return new Vector3f(foot[0], foot[1], foot[2]).normalize();
		}

		private void drawCloud(PoseStack.Pose pose, VertexConsumer vc, Bow bow, Rainbow.CloudCluster cloud, float presence,
							   float end, Vector3f right, Vector3f up) {
			if (presence <= 0.001f) {
				return;
			}
			Vector3f f = cloudDirection(bow, end);
			if (f == null) {
				return;
			}
			Vector3f side = new Vector3f(f.z, 0, -f.x);
			if (side.lengthSquared() < 1e-6f) {
				return;
			}
			side.normalize();

			float light = 0.3f + 0.7f * daylight;
			float grey = 1f - 0.25f * rain;
			float tr = 1f, tg = 1f, tb = 1f;
			float[] centre = new float[3];

			for (int p = 0; p < cloud.size.length; p++) {
				// Each puff swells in at a slightly different moment and gently billows.
				float stagger = (cloud.phase[p] % 1f) * 0.35f;
				float pr = smooth((presence - stagger) / (1f - stagger));
				if (pr <= 0.001f) {
					continue;
				}
				float billow = 1f + 0.06f * Mth.sin(t * 0.025f + cloud.phase[p]);
				float drift = Mth.sin(t * 0.008f + cloud.phase[p] * 0.7f) * cloud.size[p] * 0.08f;

				float ox = cloud.offX[p] + drift;
				float oy = cloud.offY[p] + cloud.scale * 0.11f;
				float oz = cloud.offZ[p];
				centre[0] = (f.x * (1 + oz) + side.x * ox) * sky;
				centre[1] = (f.y * (1 + oz) + oy) * sky;
				centre[2] = (f.z * (1 + oz) + side.z * ox) * sky;
				float size = cloud.size[p] * billow * (0.45f + 0.55f * pr) * sky;

				// Puffs higher in the cloud catch more light; the underside is a soft blue-grey.
				float height = Math.clamp(cloud.offY[p] / (cloud.scale * 0.75f) + 0.3f, 0f, 1f);
				float alpha = 0.88f * pr;
				drawPuff(pose, vc, centre, size, right, up, alpha, cloud.shade[p] * light * grey, height, tr, tg, tb);
			}
		}

		private static void drawPuff(PoseStack.Pose pose, VertexConsumer vc, float[] c, float size, Vector3f right, Vector3f up,
									 float alpha, float brightness, float height, float tr, float tg, float tb) {
			float[] inner = PUFF_INNER, outer = PUFF_OUTER, innerCol = PUFF_INNER_COL, outerCol = PUFF_OUTER_COL;
			for (int i = 0; i <= PUFF_SEGMENTS; i++) {
				float cx = PUFF_COS[i];
				float cy = PUFF_SIN[i];
				for (int k = 0; k < 3; k++) {
					float axisR = k == 0 ? right.x : k == 1 ? right.y : right.z;
					float axisU = k == 0 ? up.x : k == 1 ? up.y : up.z;
					inner[i * 3 + k] = c[k] + (axisR * cx + axisU * cy) * size * 0.55f;
					outer[i * 3 + k] = c[k] + (axisR * cx + axisU * cy) * size;
				}
				innerCol[i] = shade(cy * 0.55f, height);
				outerCol[i] = shade(cy, height);
			}
			float centreCol = shade(0.15f, height);
			for (int i = 0; i < PUFF_SEGMENTS; i++) {
				// Core: centre fan.
				puffVertex(vc, pose, c[0], c[1], c[2], centreCol, brightness, alpha, tr, tg, tb);
				puffVertex(vc, pose, inner, i, innerCol[i], brightness, alpha * 0.8f, tr, tg, tb);
				puffVertex(vc, pose, inner, i + 1, innerCol[i + 1], brightness, alpha * 0.8f, tr, tg, tb);
				puffVertex(vc, pose, c[0], c[1], c[2], centreCol, brightness, alpha, tr, tg, tb);
				// Feathered rim fading to fully transparent: this is what makes the puff look soft.
				puffVertex(vc, pose, inner, i, innerCol[i], brightness, alpha * 0.8f, tr, tg, tb);
				puffVertex(vc, pose, outer, i, outerCol[i], brightness, 0f, tr, tg, tb);
				puffVertex(vc, pose, outer, i + 1, outerCol[i + 1], brightness, 0f, tr, tg, tb);
				puffVertex(vc, pose, inner, i + 1, innerCol[i + 1], brightness, alpha * 0.8f, tr, tg, tb);
			}
		}

		/** Lighter on top, cooler and darker underneath. */
		private static float shade(float localY, float height) {
			return Math.clamp(0.80f + 0.12f * localY + 0.1f * height, 0f, 1f);
		}

		private static void puffVertex(VertexConsumer vc, PoseStack.Pose pose, float[] ring, int i, float shade, float brightness,
									   float alpha, float tr, float tg, float tb) {
			puffVertex(vc, pose, ring[i * 3], ring[i * 3 + 1], ring[i * 3 + 2], shade, brightness, alpha, tr, tg, tb);
		}

		private static void puffVertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float shade, float brightness,
									   float alpha, float tr, float tg, float tb) {
			float v = shade * brightness;
			// Shadowed parts lean slightly blue, like real cumulus.
			float blue = Math.clamp(v + (1f - shade) * 0.35f * brightness, 0f, 1f);
			float r = v * tr, g = (v * 0.99f + 0.01f * blue) * tg, b = blue * tb;
			if (shaders && r < 0.45f && g < 0.45f && b < 0.5f) {
				// Shader packs treat a colour this dark as a lightning bolt and draw it solid grey-blue, so dusk
				// clouds are lifted just past that point, keeping their hue.
				float lift = 0.52f / Math.max(b, 0.05f);
				r = Math.min(r * lift, 1f);
				g = Math.min(g * lift, 1f);
				b = 0.52f;
			}
			vc.addVertex(pose, x, y, z).setColor(r, g, b, alpha);
		}

		// ---------------------------------------------------------------- leprechaun pig

		/**
		 * The pig hops out of cloud A, trots along the top of the whole rainbow, leaps onto cloud B, then turns to
		 * the player and waves until its cloud dissolves. It is a real Minecraft pig model, so it is drawn a little
		 * closer than the sky (still in front of the rainbow) where the game's fog can't hide it.
		 */
		void submitPig(SubmitNodeCollector collector) {
			Bow bow = makeBow();
			float pt = rainbow.pigTime(t);
			if (bow == null || pt < 0f) {
				return;
			}
			float fade = Math.min(smooth(pt / Rainbow.PIG_EMERGE), rainbow.cloudPresence(t, false));
			if (fade <= 0.01f) {
				return;
			}

			float renderBlocks = sky / 3f;
			float pigDistance = Math.clamp(renderBlocks * 0.45f, 20f, 64f);
			float size = PIG_SIZE * pigDistance;
			// Feet run along just inside the top edge of the band.
			double track = rainbow.angle + rainbow.halfWidth * 0.75;
			float uStart = 0.03f, uEnd = 0.93f;
			float runStart = Rainbow.PIG_EMERGE;
			float jumpStart = runStart + Rainbow.PIG_RUN;
			float waveStart = jumpStart + Rainbow.PIG_JUMP;

			RainbowPig.State state = new RainbowPig.State();
			state.ageInTicks = pt;

			// Standing spot on top of cloud B, and the pose for facing the player there.
			Vector3f cloudDir = cloudDirection(bow, 1f);
			if (cloudDir == null) {
				return;
			}
			float top = rainbow.cloudB.topHeight() + rainbow.cloudB.scale * 0.11f;
			float[] landing = toPigDistance(new float[] {cloudDir.x, cloudDir.y + top, cloudDir.z}, pigDistance);
			Quaternionf facePlayer = basis(new Vector3f(-landing[0], -landing[1], -landing[2]), new Vector3f(0, 1, 0));

			if (pt < jumpStart) {
				// Emerging, then trotting with a little bounce in its step.
				float uu = Rainbow.pigRunU(pt);
				float[] here = new float[3];
				Quaternionf rot = runPose(bow, uu, track, here);
				if (rot == null) {
					return;
				}
				float grow = 0.35f + 0.65f * smooth(pt / Rainbow.PIG_EMERGE);
				float bounce = pt < runStart ? 0f : Math.abs(Mth.sin(pt * 0.42f)) * 0.12f * size;
				float[] feet = toPigDistance(here, pigDistance);
				Vector3f lift = new Vector3f(0, 1, 0).rotate(rot).mul(bounce);
				feet[0] += lift.x;
				feet[1] += lift.y;
				feet[2] += lift.z;
				state.walkAnimationPos = pt * 0.9f;
				state.walkAnimationSpeed = pt < runStart ? 0.2f : 0.85f;
				RainbowPig.submit(collector, feet, rot, size * grow, state, fade);
				return;
			}

			if (pt < waveStart) {
				// The leap: up and over onto the cloud, turning to face the player as it lands.
				float s = (pt - jumpStart) / Rainbow.PIG_JUMP;
				float e = smooth(s);
				float[] here = new float[3];
				Quaternionf rot = runPose(bow, uEnd, track, here);
				if (rot == null) {
					return;
				}
				float[] from = toPigDistance(here, pigDistance);
				float hop = Mth.sin(s * Mth.PI) * 1.2f * size;
				float[] feet = new float[3];
				for (int k = 0; k < 3; k++) {
					feet[k] = Mth.lerp(e, from[k], landing[k]);
				}
				feet[1] += hop;
				state.walkAnimationPos = 2f;
				state.walkAnimationSpeed = 0.5f;
				RainbowPig.submit(collector, feet, new Quaternionf(rot).slerp(facePlayer, e), size, state, fade);
				return;
			}

			// On the cloud: facing the player, waving a trotter, with a happy little bob.
			float wt = pt - waveStart;
			float[] feet = landing.clone();
			feet[1] += Math.max(0f, Mth.sin(wt * 0.12f)) * 0.06f * size;
			state.wavePhase = wt * 0.32f;
			RainbowPig.submit(collector, feet, facePlayer, size, state, fade);
		}

		/**
		 * The pig's shimmer trail: little sparkles dropped behind it as it runs, each twinkling, drifting down a
		 * touch and fading out. Sparkles are dropped at fixed moments so they stay put once dropped.
		 */
		private void drawPigTrail(PoseStack.Pose pose, VertexConsumer vc, Bow bow, Vector3f right, Vector3f up) {
			float pt = rainbow.pigTime(t);
			float runStart = Rainbow.PIG_EMERGE;
			float runEnd = runStart + Rainbow.PIG_RUN;
			if (pt < runStart) {
				return;
			}
			float fadeAll = rainbow.cloudPresence(t, false);
			float interval = 2.5f;
			float life = 50f;
			float size0 = (float) (rainbow.halfWidth * sky) * 0.35f;
			float[] c = new float[3];
			int newest = (int) Math.floor(Math.min(pt, runEnd) / interval);
			int oldest = (int) Math.ceil((pt - life) / interval);
			for (int k = Math.max(oldest, (int) Math.ceil(runStart / interval)); k <= newest; k++) {
				float born = k * interval;
				float age = pt - born;
				if (age < 0f || age > life) {
					continue;
				}
				float life01 = age / life;
				// Stable pseudo-random numbers for this sparkle.
				float h1 = hash(k * 12.9898f), h2 = hash(k * 78.233f), h3 = hash(k * 37.719f);
				double angle = rainbow.angle + rainbow.halfWidth * (0.75 + (h1 - 0.5) * 0.9 - life01 * 0.5);
				float uu = Rainbow.pigRunU(born) + (h2 - 0.5f) * 0.006f;
				if (!bandPoint(bow, uu, angle, c)) {
					continue;
				}
				c[0] *= 0.996f;
				c[1] *= 0.996f;
				c[2] *= 0.996f;
				float twinkle = 0.65f + 0.35f * Mth.sin(t * 0.9f + h3 * 20f);
				float a = (1f - life01) * (1f - life01) * twinkle * fadeAll * Math.min(light * 1.3f, 1f);
				if (a <= 0.01f) {
					continue;
				}
				// Gold, white and soft rainbow glints.
				float r, g, b;
				if (h3 < 0.45f) {
					r = 1f; g = 0.85f; b = 0.35f;
				} else if (h3 < 0.75f) {
					r = 1f; g = 1f; b = 1f;
				} else {
					float[] col = bandColour(SPECTRUM, h1 * 2f - 1f, false, 1f);
					r = Mth.lerp(0.5f, col[0], 1f); g = Mth.lerp(0.5f, col[1], 1f); b = Mth.lerp(0.5f, col[2], 1f);
				}
				float size = size0 * (0.6f + 0.6f * h2) * (1f - 0.5f * life01);
				glow(pose, vc, c, size, right, up, r, g, b, a * 0.8f);
				star(pose, vc, c, size * 2.4f, size * 0.14f, t * 0.03f + h1 * 6f, right, up, r, g, b, a);
			}
		}

		private static float hash(float x) {
			float v = Mth.sin(x) * 43758.547f;
			return v - (float) Math.floor(v);
		}

		/** Where the pig stands on the arc at u (written into {@code here}) and how it is turned to run along it. */
		private Quaternionf runPose(Bow bow, float uu, double track, float[] here) {
			float[] outward = new float[3], ahead = new float[3];
			if (!bandPoint(bow, uu, track, here) || !bandPoint(bow, uu, track + 0.05, outward)
					|| !bandPoint(bow, Math.min(uu + 0.01f, 1f), track, ahead)) {
				return null;
			}
			Vector3f forward = new Vector3f(ahead[0] - here[0], ahead[1] - here[1], ahead[2] - here[2]);
			Vector3f up = new Vector3f(outward[0] - here[0], outward[1] - here[1], outward[2] - here[2]);
			return basis(forward, up);
		}

		/** Rotation that turns model +Z to {@code forward} and +Y as close to {@code up} as possible. */
		private static Quaternionf basis(Vector3f forward, Vector3f up) {
			Vector3f z = new Vector3f(forward).normalize();
			Vector3f y = new Vector3f(up).sub(new Vector3f(z).mul(up.dot(z)));
			if (y.lengthSquared() < 1e-8f) {
				y.set(0, 1, 0);
			}
			y.normalize();
			Vector3f x = new Vector3f(y).cross(z).normalize();
			return new Quaternionf().setFromNormalized(new Matrix3f(x, y, z));
		}

		/** Slides a sky point in along the line of sight to the pig's distance. */
		private static float[] toPigDistance(float[] p, float distance) {
			float len = (float) Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
			float k = len < 1e-5f ? 0f : distance / len;
			return new float[] {p[0] * k, p[1] * k, p[2] * k};
		}

		private static float smooth(float x) {
			x = Math.clamp(x, 0f, 1f);
			return x * x * (3f - 2f * x);
		}
	}

	/**
	 * A ring on the sky centred on the antisolar point A. A point at angle {@code angle} from A and position
	 * {@code phi} around the ring points along cos(angle)*A + sin(angle)*(cos(phi)*R + sin(phi)*U).
	 */
	private record Bow(Vector3f a, Vector3f u, Vector3f r, int direction, float sky) {
		private static final double FOOT_SIN = Math.sin(Rainbow.FOOT_ELEVATION);

		/** The phi where a ring of this angle comes down to the feet's height, or NaN if it never rises that high. */
		double footPhi(double angle) {
			double denom = Math.sin(angle) * u.y;
			if (denom < 1e-6) {
				return Double.NaN;
			}
			double v = (FOOT_SIN - Math.cos(angle) * a.y) / denom;
			if (v >= 0.999) {
				return Double.NaN;
			}
			return Math.asin(Math.max(v, -1.0));
		}

		/** Position around the arc: t = 0 is the foot in cloud A, t = 1 is the far foot. */
		double phi(double phi0, double t) {
			double span = Math.PI - 2 * phi0;
			return direction > 0 ? phi0 + t * span : Math.PI - phi0 - t * span;
		}

		/** Like {@link #point}, with the sines and cosines already worked out. */
		void pointCS(double cp, double sp, double ca, double sa, float[] out, int offset) {
			out[offset] = (float) ((ca * a.x + sa * (cp * r.x + sp * u.x)) * sky);
			out[offset + 1] = (float) ((ca * a.y + sa * (cp * r.y + sp * u.y)) * sky);
			out[offset + 2] = (float) ((ca * a.z + sa * (cp * r.z + sp * u.z)) * sky);
		}

		void point(double phi, double angle, float[] out, int offset) {
			double ca = Math.cos(angle);
			double sa = Math.sin(angle);
			double cp = Math.cos(phi);
			double sp = Math.sin(phi);
			out[offset] = (float) ((ca * a.x + sa * (cp * r.x + sp * u.x)) * sky);
			out[offset + 1] = (float) ((ca * a.y + sa * (cp * r.y + sp * u.y)) * sky);
			out[offset + 2] = (float) ((ca * a.z + sa * (cp * r.z + sp * u.z)) * sky);
		}
	}
}
