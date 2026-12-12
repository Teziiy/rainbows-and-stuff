package com.rainbows.client;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * One rainbow event and how far through its life it is.
 *
 * Like a real rainbow, it has no position in the world. It is a ring of light around the point directly opposite the
 * sun (where the shadow of your head points), so it moves with the viewer and sinks or rises as the sun moves. The
 * ground cuts off the bottom of the ring; here its "feet" rest in clouds just above the horizon.
 *
 * Timeline (all in ticks):
 *   1. CLOUDS_IN  - the end clouds billow into existence
 *   2. GROW       - the arc draws itself out of cloud A and lands in cloud B
 *   3. HOLD       - the rainbow shines for a random amount of time
 *   4. RETRACT    - the tail lifts out of cloud A and the arc dwindles back into cloud B
 *                   (one-cloud rainbows shrink back into their only cloud instead)
 *   5. CLOUDS_OUT - the clouds dissolve away
 */
public final class Rainbow {
	public static final int CLOUDS_IN = 60;
	public static final int GROW = 140;
	public static final int RETRACT = 200;
	public static final int CLOUDS_OUT = 80;

	/** How high above the horizon the feet (and their clouds) sit. */
	public static final double FOOT_ELEVATION = Math.toRadians(3.5);

	/** Leprechaun pig timings (ticks after the rainbow has fully grown). */
	public static final int PIG_DELAY = 20;
	public static final int PIG_EMERGE = 16;
	public static final int PIG_RUN = 280;
	public static final int PIG_JUMP = 34;
	/** The pig needs this long on stage to do its full run and wave. */
	public static final int PIG_MIN_HOLD = PIG_DELAY + PIG_EMERGE + PIG_RUN + PIG_JUMP + 220;

	/** Every kind of rainbow, with how often it turns up naturally (relative weights). */
	public enum Kind {
		NORMAL("normal", 52),
		DOUBLE("double", 12),
		SMALL("small", 10),
		GIANT("giant", 9),
		HALF("half", 6),
		QUARTER("quarter", 4),
		ONE_CLOUD("onecloud", 6),
		PIG("pig", 0.4);

		public final String id;
		public final double weight;

		Kind(String id, double weight) {
			this.id = id;
			this.weight = weight;
		}

		public static Kind random(RandomSource random) {
			return random(random, false);
		}

		/** A weighted random daytime kind; with {@code onlyEnabled}, skipping kinds turned off in the settings. */
		public static Kind random(RandomSource random, boolean onlyEnabled) {
			RainbowsConfig config = RainbowsConfig.get();
			double total = 0;
			for (Kind k : values()) {
				if (!onlyEnabled || config.kindEnabled(k)) {
					total += k.weight;
				}
			}
			if (total <= 0) {
				return null;
			}
			double roll = random.nextDouble() * total;
			for (Kind k : values()) {
				if (!onlyEnabled || config.kindEnabled(k)) {
					roll -= k.weight;
					if (roll < 0 && k.weight > 0) {
						return k;
					}
				}
			}
			return onlyEnabled ? null : NORMAL;
		}
	}

	public final Kind kind;
	/** Angular radius of the middle of the bow, and half the band's width (radians). */
	public final double angle, halfWidth;
	/** Whether a fainter, colour-reversed second bow sits outside the first. */
	public final boolean secondBow;
	/** How much of the full arc is drawn: 1 = foot to foot, 0.5 = up to the top, and so on. */
	public final float span;
	/** One-cloud rainbows have no cloud at the far end; it fades into the haze instead. */
	public final boolean hasCloudB;
	public final boolean pig;
	/** How vivid the weather made it: about 0.7 for a distant shower up to 1.3 just after a thunderstorm. */
	public final float vividness;
	/** True for rainbows made with /rainbow: they show up whatever the sun is doing. */
	public final boolean forced;

	/** +1 grows left-to-right, -1 grows right-to-left (as seen by the viewer). */
	public final int direction;
	public final int holdTicks;
	public final float cloudScale;
	public final CloudCluster cloudA, cloudB;
	/** Null for rainbows without any twinkle. */
	public final Sparkles sparkles;

	private int age;

	public Rainbow(Kind kind, int holdTicks, boolean forced, float vividness, RandomSource random) {
		this.kind = kind;
		this.forced = forced;
		this.vividness = vividness;
		this.direction = random.nextBoolean() ? 1 : -1;

		double degrees = switch (kind) {
			case SMALL -> 40 + random.nextDouble() * 5;
			case GIANT -> 76 + random.nextDouble() * 6;
			case PIG -> 66 + random.nextDouble() * 4;
			default -> 60 + random.nextDouble() * 9;
		};
		degrees = Math.min(degrees * RainbowsConfig.get().size, 86);
		this.angle = Math.toRadians(degrees);
		// A real bow is about 2 degrees wide at 42 degrees; keep the same proportions as it grows.
		this.halfWidth = this.angle * (1.6 / 58.0);
		this.span = switch (kind) {
			case HALF -> 0.5f;
			case QUARTER -> 0.27f;
			default -> 1f;
		};
		// Bright light after a storm makes the second bow much more likely to show.
		float stormBonus = vividness > 1.1f ? 0.25f : 0f;
		this.secondBow = kind == Kind.DOUBLE || (kind == Kind.NORMAL && random.nextFloat() < 0.25f + stormBonus)
				|| (kind == Kind.GIANT && random.nextFloat() < 0.4f + stormBonus);
		this.hasCloudB = kind != Kind.ONE_CLOUD;
		this.pig = kind == Kind.PIG;
		this.holdTicks = pig ? Math.max(holdTicks, PIG_MIN_HOLD) : holdTicks;

		this.cloudScale = (float) (0.085 * degrees / 58.0);
		this.cloudA = new CloudCluster(random, cloudScale);
		this.cloudB = new CloudCluster(random, cloudScale);
		// Some rainbows are simply clear and calm; the rest get a light scattering of glints.
		this.sparkles = random.nextFloat() < 0.4f ? null : new Sparkles(random, 14 + random.nextInt(12));
	}

	public void tick() {
		age++;
	}

	public boolean isFinished() {
		return age > CLOUDS_IN + GROW + holdTicks + RETRACT + CLOUDS_OUT;
	}

	public boolean isExiting() {
		return age >= CLOUDS_IN + GROW + holdTicks;
	}

	/** Skip straight to the exit animation (used by /rainbow clear, or when the sun moves out of position). */
	public void beginExit() {
		int retractStart = CLOUDS_IN + GROW + holdTicks;
		if (age < retractStart) {
			age = retractStart;
		}
	}

	public float age(float partialTick) {
		return age + partialTick;
	}

	/** 0..1 how "puffed up" a cloud is. The cloud the rainbow retreats into lingers longest. */
	public float cloudPresence(float t, boolean isA) {
		float in = isA ? smooth(t / CLOUDS_IN) : smooth((t - CLOUDS_IN * 0.5f) / CLOUDS_IN);
		float retractStart = CLOUDS_IN + GROW + holdTicks;
		boolean lingers = !isA || !hasCloudB;
		float outStart = lingers ? retractStart + RETRACT : retractStart + RETRACT * 0.55f;
		float out = 1f - smooth((t - outStart) / CLOUDS_OUT);
		return Math.min(in, out);
	}

	/**
	 * Which part of the arc (0 = start in cloud A, 1 = far end) is currently visible. Returns {start, end}.
	 */
	public float[] visibleRange(float t) {
		float grow = easeInOut(Math.clamp((t - CLOUDS_IN) / GROW, 0f, 1f));
		float retract = easeInOut(Math.clamp((t - CLOUDS_IN - GROW - holdTicks) / RETRACT, 0f, 1f));
		if (!hasCloudB) {
			// Nothing to dwindle into at the far end: shrink back into the cloud it came from.
			return new float[] {0f, grow * (1f - retract)};
		}
		return new float[] {retract, grow};
	}

	/** Overall brightness of the bands: swells in while growing, and softens a little as it retracts. */
	public float bandIntensity(float t) {
		float in = smooth((t - CLOUDS_IN) / (GROW * 0.6f));
		float retractT = (t - CLOUDS_IN - GROW - holdTicks) / RETRACT;
		float out = 1f - 0.35f * smooth(retractT);
		return in * out;
	}

	/** Ticks since the pig's act began (negative before it starts). */
	public float pigTime(float t) {
		return t - (CLOUDS_IN + GROW + PIG_DELAY);
	}

	/** Where the pig is along the arc (0..1) while it runs; {@code pt} is {@link #pigTime}. */
	public static float pigRunU(float pt) {
		float s = Math.clamp((pt - PIG_EMERGE) / PIG_RUN, 0f, 1f);
		float progress = (float) (s - Math.sin(s * Math.PI * 2) / (Math.PI * 2));
		return Mth.lerp(progress, 0.03f, 0.93f);
	}

	public static String displayName(Kind kind) {
		return switch (kind) {
			case NORMAL -> "Normal";
			case DOUBLE -> "Double";
			case SMALL -> "Small";
			case GIANT -> "Giant";
			case HALF -> "Half";
			case QUARTER -> "Quarter";
			case ONE_CLOUD -> "One cloud";
			case PIG -> "Leprechaun pig";
		};
	}

	static float smooth(float x) {
		x = Math.clamp(x, 0f, 1f);
		return x * x * (3f - 2f * x);
	}

	private static float easeInOut(float x) {
		// Smoother-step: zero velocity and acceleration at both ends.
		return x * x * x * (x * (x * 6f - 15f) + 10f);
	}

	/**
	 * Little points of light scattered through the bow. Each one spends most of its time invisible and briefly
	 * glints now and then, so only a handful are lit at any moment.
	 */
	public static final class Sparkles {
		/** Position along the arc (0..1) and across the band (-1 inner .. +1 outer). */
		public final float[] u, s;
		public final float[] speed, phase, size;

		Sparkles(RandomSource random, int count) {
			u = new float[count];
			s = new float[count];
			speed = new float[count];
			phase = new float[count];
			size = new float[count];
			for (int i = 0; i < count; i++) {
				u[i] = 0.04f + random.nextFloat() * 0.92f;
				s[i] = (random.nextFloat() * 2f - 1f) * 0.85f;
				speed[i] = 0.018f + random.nextFloat() * 0.025f;
				phase[i] = random.nextFloat() * Mth.TWO_PI;
				size[i] = 0.7f + random.nextFloat() * 0.6f;
			}
		}

		/** 0..1 brightness of sparkle i at time t: a short soft flash once per cycle. */
		public float glint(int i, float t) {
			float wave = Mth.sin(t * speed[i] + phase[i]);
			if (wave <= 0.96f) {
				return 0f;
			}
			float x = (wave - 0.96f) / 0.04f;
			return x * x * (3f - 2f * x);
		}
	}

	/**
	 * A puffy cloud made of soft overlapping blobs, laid out around a rainbow foot. Offsets are angles in radians
	 * (sideways, up, and a little towards/away from the viewer so the nearer puffs cover the foot of the arc).
	 */
	public static final class CloudCluster {
		public final float scale;
		public final float[] offX, offY, offZ, size, phase, shade;

		CloudCluster(RandomSource random, float scale) {
			this.scale = scale;
			int count = 16 + random.nextInt(6);
			offX = new float[count];
			offY = new float[count];
			offZ = new float[count];
			size = new float[count];
			phase = new float[count];
			shade = new float[count];
			for (int i = 0; i < count; i++) {
				// Wide and flat-bottomed like a cumulus: spread sideways, bunch upward.
				double a = random.nextDouble() * Math.PI * 2;
				double r = Math.sqrt(random.nextDouble());
				offX[i] = (float) (Math.cos(a) * r * scale * 1.6);
				offZ[i] = (float) (Math.sin(a) * r * scale * 0.9);
				offY[i] = (float) (random.nextDouble() * scale * 0.75 * (1.0 - r * 0.6)) - scale * 0.1f;
				size[i] = scale * (0.55f + random.nextFloat() * 0.55f) * (1.15f - (float) r * 0.35f);
				phase[i] = random.nextFloat() * 100f;
				shade[i] = 0.9f + random.nextFloat() * 0.1f;
			}
		}

		/** Height of the top of the cloud above its centre (radians), for things that stand on it. */
		public float topHeight() {
			return scale * 0.75f;
		}
	}
}
