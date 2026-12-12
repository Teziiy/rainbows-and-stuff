package com.rainbows.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

/**
 * Decides when rainbows appear. Everything is client-side: each player sees their own sky (just like real life, where
 * everyone sees their own rainbow).
 *
 * Like the real thing, a rainbow needs the sun fairly low in the sky (morning or late afternoon); when the sun climbs
 * too high the bow would sink below the horizon, and once the sun sets there's no light to make one.
 *
 * - Shortly after rain stops: very likely (about 20 seconds on average, for a few minutes).
 * - While it's raining, with the sun low: occasionally (about every 4 minutes).
 * - Otherwise (a passing shower somewhere): rarely.
 */
public final class RainbowManager {
	/** The sun must be between these heights (degrees) for a rainbow to start. */
	public static final double MIN_SUN = 0.0;
	public static final double MAX_SUN = 42.0;
	/** Past these, an existing rainbow fades away (sun set, or the bow has sunk too low to see). */
	private static final double END_SUN_LOW = -1.5;
	private static final double END_SUN_HIGH = 48.0;

	private static final int AFTER_RAIN_WINDOW = 20 * 60 * 3;
	private static final int COOLDOWN = 20 * 120;

	private static Rainbow active;
	private static int afterRainTicks;
	private static boolean afterStorm;
	private static int cooldown;
	private static boolean wasRaining, wasThundering;
	private static boolean waterNearby;
	private static ClientLevel lastLevel;
	private static final RandomSource RANDOM = RandomSource.create();

	private RainbowManager() {
	}

	public static Rainbow active() {
		return active;
	}

	/** Whether there's open sea around the player (checked once a second; used for reflections). */
	public static boolean waterNearby() {
		return waterNearby;
	}

	public static void tick(Minecraft mc) {
		ClientLevel level = mc.level;
		if (level != lastLevel) {
			// New world or dimension change: start fresh.
			lastLevel = level;
			active = null;
			afterRainTicks = 0;
			cooldown = 20 * 20;
			wasRaining = level != null && level.isRaining();
			wasThundering = level != null && level.isThundering();
		}
		if (level == null || mc.player == null || mc.isPaused()) {
			return;
		}
		if (level.getGameTime() % 20 == 0) {
			waterNearby = checkWater(level, mc.player.blockPosition());
		}

		double sun = RainbowRenderer.sunElevationDegrees();

		if (active != null) {
			active.tick();
			if (!active.forced && !active.isExiting() && (sun < END_SUN_LOW || sun > END_SUN_HIGH)) {
				active.beginExit();
			}
			if (active.isFinished()) {
				active = null;
				cooldown = COOLDOWN;
			}
		}

		boolean raining = level.getRainLevel(1f) > 0.2f;
		boolean thundering = level.getThunderLevel(1f) > 0.5f;
		if (raining && thundering) {
			wasThundering = true;
		}
		if (wasRaining && !raining) {
			afterRainTicks = AFTER_RAIN_WINDOW;
			afterStorm = wasThundering;
			wasThundering = false;
		}
		wasRaining = raining;
		if (afterRainTicks > 0) {
			afterRainTicks--;
		}
		if (cooldown > 0) {
			cooldown--;
		}

		RainbowsConfig config = RainbowsConfig.get();
		if (active != null || cooldown > 0 || !config.naturalRainbows || !level.dimension().equals(Level.OVERWORLD)) {
			return;
		}

		int chance;
		int hold;
		Rainbow.Kind kind;
		if (sunIsRight(sun)) {
			if (afterRainTicks > 0) {
				chance = 400;
				hold = 20 * (90 + RANDOM.nextInt(120));
			} else if (raining) {
				chance = 20 * 60 * 4;
				hold = 20 * (45 + RANDOM.nextInt(90));
			} else {
				chance = 12000;
				hold = 20 * (40 + RANDOM.nextInt(80));
			}
			kind = null; // picked only if the roll succeeds
		} else {
			return;
		}
		chance = Math.max(1, (int) Math.round(chance / config.frequency));
		if (RANDOM.nextInt(chance) == 0) {
			if (kind == null) {
				kind = Rainbow.Kind.random(RANDOM, true);
				if (kind == null) {
					return; // every kind is switched off
				}
			}
			spawn(kind, hold, false);
			afterRainTicks = 0;
		}
	}

	/** How vivid a rainbow would be right now: after a thunderstorm the light is clearest, drizzle gives a faint one. */
	private static float currentVividness(ClientLevel level) {
		if (!RainbowsConfig.get().weatherVividness || level == null) {
			return 1f;
		}
		if (afterRainTicks > 0) {
			return afterStorm ? 1.3f : 1.05f;
		}
		float rain = level.getRainLevel(1f);
		if (rain > 0.2f) {
			return level.getThunderLevel(1f) > 0.5f ? 1.1f : 0.85f;
		}
		// Clear skies here: the rain is a distant shower.
		return 0.72f;
	}

	/** Samples the sea-level layer around the player for water. */
	private static boolean checkWater(ClientLevel level, BlockPos player) {
		int y = level.getSeaLevel() - 1;
		int found = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int dx = -48; dx <= 48; dx += 12) {
			for (int dz = -48; dz <= 48; dz += 12) {
				pos.set(player.getX() + dx, y, player.getZ() + dz);
				if (level.getFluidState(pos).is(FluidTags.WATER) && ++found >= 6) {
					return true;
				}
			}
		}
		return false;
	}

	/** Called when the settings screen closes. */
	public static void settingsChanged() {
		RainbowRenderer.invalidate();
	}

	public static boolean sunIsRight(double sunElevation) {
		return sunElevation >= MIN_SUN && sunElevation <= MAX_SUN;
	}

	/**
	 * Start a rainbow of the given kind (it always appears opposite the sun). Forced rainbows (from /rainbow)
	 * show up whatever the sun is doing.
	 */
	public static Rainbow spawn(Rainbow.Kind kind, int holdTicks, boolean forced) {
		active = new Rainbow(kind, holdTicks, forced, currentVividness(Minecraft.getInstance().level), RANDOM);
		return active;
	}

	public static Rainbow.Kind randomKind() {
		return Rainbow.Kind.random(RANDOM);
	}

	public static boolean clear() {
		if (active == null) {
			return false;
		}
		active.beginExit();
		return true;
	}
}
