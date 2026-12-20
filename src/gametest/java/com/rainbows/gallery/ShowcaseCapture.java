package com.rainbows.gallery;

import com.rainbows.client.Rainbow;
import com.rainbows.client.RainbowManager;
import com.rainbows.client.RainbowRenderer;
import com.rainbows.client.RainbowsConfig;
import com.rainbows.client.RainbowsSettingsScreen;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import org.joml.Vector3f;

/**
 * Films the footage for the Modrinth page: one clip per feature, with a shader pack on. Every clip is a folder of
 * numbered frames; how many game ticks pass between frames is written to {@code ticks.txt} so the page can label
 * time-lapses and slow motion honestly. Run with RAINBOWS_GALLERY_ONLY=showcase.
 */
final class ShowcaseCapture {
	private static final int W = 1600, H = 900;

	private final ClientGameTestContext ctx;
	private final TestServerContext server;
	private final Path out;
	private final int x, y, z, sea;
	private final float yaw;

	ShowcaseCapture(ClientGameTestContext ctx, TestServerContext server, Path out, int[] coast, int seaLevel) {
		this.ctx = ctx;
		this.server = server;
		this.out = out;
		this.x = coast[0];
		this.y = coast[1];
		this.z = coast[2];
		this.sea = coast[3];
		this.yaw = sea < 0 ? 90f : -90f;
		this.morning = sea < 0;
		this.seaLevel = seaLevel;
	}

	private final int seaLevel;
	private float pigX;
	/** Height above the coast for shots of the clouds, so the land drops below the horizon behind them. */
	private static final float PIG_UP = 34;
	private final boolean morning;

	void run() {
		shaders(true);
		ctx.waitTicks(100);
		String only = System.getenv("RAINBOWS_SHOT");

		// 1. A real storm passing, and the rainbow that appears on its own afterwards (default settings).
		if (want(only, "storm")) {
			fov(80);
			look(0, 0, 0, yaw, -14f);
			ctx.runOnClient(mc -> {
				RainbowManager.clear();
				RainbowsConfig.get().naturalRainbows = true;
			});
			server.runCommand("weather thunder");
			ctx.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) > 0.95f && mc.level.getThunderLevel(1f) > 0.95f, 1200);
			ctx.waitTicks(40);
			Path dir = clipDir("storm", 10);
			int n = 0;
			for (int i = 0; i < 6; i++) {
				frame(dir, n++);
				ctx.waitTicks(10);
			}
			server.runCommand("weather clear");
			int grownAt = -1;
			for (int i = 0; i < 160; i++) {
				frame(dir, n++);
				ctx.waitTicks(10);
				Rainbow r = ctx.computeOnClient(mc -> RainbowManager.active());
				if (r != null && grownAt < 0 && ctx.computeOnClient(mc -> r.age(0f)) > Rainbow.CLOUDS_IN + Rainbow.GROW + 10) {
					grownAt = n;
				}
				if (grownAt > 0 && n >= grownAt + 12) {
					break;
				}
			}
			log("storm: natural rainbow " + (grownAt > 0 ? "appeared" : "DID NOT appear") + ", " + n + " frames");
			ctx.runOnClient(mc -> RainbowsConfig.get().naturalRainbows = false);
		}
		ctx.runOnClient(mc -> RainbowsConfig.get().naturalRainbows = false);

		// 2. Hero: a rainbow growing out of its cloud over the sea, camera gently pushing in.
		if (want(only, "grow")) {
			afterStorm();
			fov(90);
			look(0, 0, 0, yaw, -16f);
			spawnNormal(false);
			clip("grow", 105, 2, i -> look(sea * i * 0.12f, 0, 0, yaw, -16f));
		}

		// 3. You can never reach it: flying out to sea at speed, the bow stays put.
		if (want(only, "chase")) {
			fov(85);
			look(0, 4, 0, yaw, -10f);
			ensureGrown(Rainbow.Kind.NORMAL);
			clip("chase", 120, 1, i -> look(sea * (i * 0.9f), 4, 0, yaw, -10f));
		}

		// 4. Double rainbow, slow pan across the dark band between the bows.
		if (want(only, "double")) {
			afterStorm();
			fov(85);
			look(0, 0, 0, yaw - 10f, -20f);
			grown(Rainbow.Kind.DOUBLE);
			clip("double", 90, 1, i -> look(0, 0, 0, yaw - 10f + i * 0.22f, -20f));
		}

		// 5. Each shape.
		if (want(only, "types")) {
			afterStorm();
			for (Rainbow.Kind kind : new Rainbow.Kind[] {Rainbow.Kind.GIANT, Rainbow.Kind.SMALL, Rainbow.Kind.HALF,
					Rainbow.Kind.QUARTER, Rainbow.Kind.ONE_CLOUD}) {
				fov(kind == Rainbow.Kind.GIANT ? 100 : 88);
				float p = kind == Rainbow.Kind.GIANT ? -24f : -16f;
				look(0, 0, 0, yaw - 3f, p);
				grown(kind);
				clip("type_" + kind.id, 40, 1, i -> look(0, 0, 0, yaw - 3f + i * 0.15f, p));
			}
		}

		// 6. Weather sets the mood: the same view in steady rain, then just after a thunderstorm.
		if (want(only, "weather")) {
			fov(88);
			look(0, 0, 0, yaw, -16f);
			ctx.runOnClient(mc -> RainbowManager.clear());
			server.runCommand("weather rain");
			ctx.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) > 0.95f, 1200);
			ctx.waitTicks(20);
			grown(Rainbow.Kind.NORMAL);
			clip("weather_rain", 30, 1, i -> look(0, 0, 0, yaw + i * 0.05f, -16f));
			afterStorm();
			grown(Rainbow.Kind.NORMAL);
			clip("weather_storm", 30, 1, i -> look(0, 0, 0, yaw + i * 0.05f, -16f));
		}

		// 7. The leprechaun pig: tracked with a long lens along the whole run, then the wave in slow motion.
		if (want(only, "pig")) {
			afterStorm();
			fov(100);
			// out over the water, so no trees or cliffs get between the camera and the clouds
			pigX = sea * 30;
			look(pigX, PIG_UP, 0, yaw, -24f);
			ctx.runOnClient(mc -> RainbowManager.spawn(Rainbow.Kind.PIG, 20 * 120, true));
			ctx.waitFor(mc -> {
				Rainbow r = RainbowManager.active();
				return r != null && r.pigTime(r.age(0f)) >= Rainbow.PIG_EMERGE - 14;
			}, 600);
			fov(38);
			clip("pig_run", 165, 2, i -> aimAtPig());
			Vector3f landing = ctx.computeOnClient(mc -> RainbowRenderer.arcDirection(1f, 1.6));
			if (landing != null) {
				fov(30);
				float wy = yawOf(landing), wp = pitchOf(landing);
				look(pigX, PIG_UP, 0, wy, wp);
				ctx.waitTicks(4);
				clip("pig_wave", 60, 1, i -> look(pigX, PIG_UP, 0, wy, wp));
			}
		}

		// 8. Twinkling glints, through a long lens on the top of the bow.
		if (want(only, "sparkles")) {
			afterStorm();
			fov(100);
			look(0, 0, 0, yaw, -24f);
			spawnNormal(true);
			ctx.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + 10);
			Vector3f top = ctx.computeOnClient(mc -> RainbowRenderer.arcDirection(0.5f, 0));
			if (top != null) {
				fov(30);
				clip("sparkles", 110, 1, i -> look(0, 0, 0, yawOf(top) - 3f + i * 0.05f, pitchOf(top)));
			}
			// 9. Macro on the soft cloud at the foot of the bow.
			Vector3f foot = ctx.computeOnClient(mc -> RainbowRenderer.arcDirection(0.02f, 0));
			if (foot != null) {
				fov(30);
				float mx = sea * 30;
				clip("macro", 60, 1, i -> look(mx, PIG_UP, 0, yawOf(foot) - 1.5f + i * 0.04f, pitchOf(foot) + 1.5f));
			}
		}

		// 10. Reflection: the camera sinks towards the sea and the mirrored bow appears on the water.
		if (want(only, "reflect")) {
			fov(100);
			int ox = sea * 70;
			ctx.runOnClient(mc -> RainbowsConfig.get().brightness = 1.4);
			look(ox, 2, 0, yaw, 2f);
			ensureGrown(Rainbow.Kind.NORMAL);
			clip("reflect", 90, 1, i -> look(ox + sea * i * 0.15f, 2, 0, yaw, 2f));
			ctx.runOnClient(mc -> RainbowsConfig.get().brightness = 1.0);
		}

		// 11. Real optics: as the morning sun climbs, the bow sinks into the horizon.
		if (want(only, "sink")) {
			fov(100);
			look(0, 0, 0, yaw, -18f);
			int start = morning ? 23400 : 10900, step = 20;
			server.runCommand("time set " + start);
			afterStorm();
			grown(Rainbow.Kind.NORMAL);
			Path dir = clipDir("sink", step);
			for (int i = 0; i < 90; i++) {
				server.runCommand("time set " + ((start + i * step) % 24000));
				ctx.waitTicks(2);
				frame(dir, i);
			}
			server.runCommand("time set " + (morning ? 500 : 11500));
		}

		// 12. Sending it away with /rainbow clear: it shrinks back into its clouds.
		if (want(only, "clear")) {
			fov(90);
			look(0, 0, 0, yaw, -16f);
			afterStorm();
			grown(Rainbow.Kind.NORMAL);
			Path dir = clipDir("clear", 3);
			int n = 0;
			for (int i = 0; i < 10; i++) {
				frame(dir, n++);
				ctx.waitTicks(3);
			}
			ctx.runOnClient(mc -> mc.player.connection.sendCommand("rainbow clear"));
			for (int i = 0; i < 96; i++) {
				ctx.waitTicks(3);
				frame(dir, n++);
			}
		}

		// 13. Shaders off, then on: same view, same rainbow.
		if (want(only, "shaders")) {
			fov(90);
			look(0, 0, 0, yaw, -16f);
			afterStorm();
			grown(Rainbow.Kind.DOUBLE);
			Path dir = clipDir("shaders", 1);
			frame(dir, 1);
			shaders(false);
			ctx.waitTicks(60);
			frame(dir, 0);
			shaders(true);
			ctx.waitTicks(60);
		}

		// 14. The settings screen over a rainbow.
		if (want(only, "settings")) {
			fov(90);
			look(0, 0, 0, yaw, -16f);
			ensureGrown(Rainbow.Kind.NORMAL);
			ctx.runOnClient(mc -> RainbowsConfig.get().naturalRainbows = true);
			ctx.setScreen(() -> new RainbowsSettingsScreen(null));
			ctx.getInput().setCursorPos(2, 2);
			ctx.waitTicks(10);
			Path dir = clipDir("settings", 1);
			frame(dir, 0);
			ctx.setScreen(() -> null);
		}
		log("showcase done");
	}

	// ------------------------------------------------------------------ helpers

	private static boolean want(String only, String shot) {
		return only == null || only.isBlank() || ("," + only + ",").contains("," + shot + ",");
	}

	private void aimAtPig() {
		Vector3f dir = ctx.computeOnClient(mc -> {
			Rainbow r = RainbowManager.active();
			if (r == null) {
				return null;
			}
			float u = Rainbow.pigRunU(r.pigTime(r.age(0f)));
			return RainbowRenderer.arcDirection(u, 1.6);
		});
		if (dir != null) {
			look(pigX, PIG_UP, 0, yawOf(dir), pitchOf(dir));
		}
	}

	private static float yawOf(Vector3f d) {
		return (float) Math.toDegrees(Math.atan2(-d.x, d.z));
	}

	private static float pitchOf(Vector3f d) {
		return (float) -Math.toDegrees(Math.asin(Math.clamp(d.y, -1f, 1f)));
	}

	private void afterStorm() {
		server.runCommand("weather thunder");
		ctx.waitFor(mc -> mc.level != null && mc.level.getThunderLevel(1f) > 0.9f && mc.level.getRainLevel(1f) > 0.9f, 1200);
		ctx.waitTicks(5);
		server.runCommand("weather clear");
		ctx.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
		ctx.waitTicks(5);
	}

	/** Spawns a rainbow and waits until it has fully grown. */
	private void grown(Rainbow.Kind kind) {
		ctx.runOnClient(mc -> RainbowManager.spawn(kind, 20 * 120, true));
		ctx.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + 12);
	}

	/** Keeps the current rainbow if it is already up, otherwise spawns one after a storm. */
	private void ensureGrown(Rainbow.Kind kind) {
		Boolean up = ctx.computeOnClient(mc -> {
			Rainbow r = RainbowManager.active();
			return r != null && !r.isExiting() && r.age(0f) > Rainbow.CLOUDS_IN + Rainbow.GROW;
		});
		if (!up) {
			afterStorm();
			grown(kind);
		}
	}

	/** A single-bow rainbow, with or without twinkling. */
	private void spawnNormal(boolean sparkles) {
		ctx.runOnClient(mc -> {
			for (int i = 0; i < 60; i++) {
				Rainbow r = RainbowManager.spawn(Rainbow.Kind.NORMAL, 20 * 120, true);
				if (!r.secondBow && (r.sparkles != null) == sparkles) {
					return;
				}
			}
		});
	}

	private void fov(int fov) {
		ctx.runOnClient(mc -> mc.options.fov().set(fov));
	}

	/** Puts the camera at an offset from the coast spot (dx towards +x, dy up, dz towards +z). */
	private void look(float dx, float dy, float dz, float yaw, float pitch) {
		server.runCommand(String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f %.3f %.3f",
				x + 0.5f + dx, (float) y + dy, z + 0.5f + dz, yaw, pitch));
	}

	private void clip(String name, int frames, int step, IntConsumer camera) {
		Path dir = clipDir(name, step);
		for (int i = 0; i < frames; i++) {
			camera.accept(i);
			ctx.waitTicks(step);
			frame(dir, i);
		}
	}

	private Path clipDir(String name, int ticksPerFrame) {
		Path dir = out.resolve(name);
		try {
			if (Files.exists(dir)) {
				try (var s = Files.list(dir)) {
					s.forEach(p -> p.toFile().delete());
				}
			}
			Files.createDirectories(dir);
			Files.writeString(dir.resolve("ticks.txt"), Integer.toString(ticksPerFrame));
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		log("clip " + name);
		return dir;
	}

	private void frame(Path dir, int n) {
		ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", n))
				.withSize(W, H).withDestinationDir(dir).disableCounterPrefix());
	}

	private void shaders(boolean on) {
		String packEnv = System.getenv("RAINBOWS_SHADER_PACK");
		if (packEnv == null) {
			return;
		}
		ctx.runOnClient(mc -> {
			try {
				Path pack = Path.of(packEnv);
				Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
				Path packs = (Path) iris.getMethod("getShaderpacksDirectory").invoke(null);
				Files.createDirectories(packs);
				Path target = packs.resolve(pack.getFileName());
				if (!Files.exists(target)) {
					Files.copy(pack, target, StandardCopyOption.REPLACE_EXISTING);
				}
				Object config = iris.getMethod("getIrisConfig").invoke(null);
				config.getClass().getMethod("setShaderPackName", String.class).invoke(config, pack.getFileName().toString());
				config.getClass().getMethod("setShadersEnabled", boolean.class).invoke(config, on);
				config.getClass().getMethod("save").invoke(config);
				iris.getMethod("reload").invoke(null);
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
	}

	private static void log(String s) {
		System.out.println("[showcase] " + s);
	}
}
