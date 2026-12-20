package com.rainbows.gallery;

import com.mojang.datafixers.util.Pair;
import com.rainbows.client.Rainbow;
import com.rainbows.client.RainbowManager;
import com.rainbows.client.RainbowRenderer;
import com.rainbows.client.RainbowsConfig;
import com.rainbows.client.RainbowsSettingsScreen;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Vector3f;

/**
 * Drives the game by itself to capture the Modrinth gallery: finds a coastline, sets up a just-after-a-thunderstorm
 * morning, summons each kind of rainbow and takes screenshots (plus frame sequences that are turned into GIFs).
 *
 * Run with ./gradlew runClientGameTest. Output goes to the folder in the RAINBOWS_GALLERY_DIR environment variable.
 */
public final class GalleryCapture implements FabricClientGameTest {
	private static final int W = 1600, H = 900;

	private Path out;
	private ClientGameTestContext ctx;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.ctx = context;
		String dir = System.getenv("RAINBOWS_GALLERY_DIR");
		out = Path.of(dir != null ? dir : "gallery");
		try {
			Files.createDirectories(out);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}

		try (TestSingleplayerContext world = context.worldBuilder()
				.setUseConsistentSettings(false)
				.adjustSettings(s -> s.setSeed("rainbows-and-stuff"))
				.create()) {
			var server = world.getServer();
			server.runCommand("gamerule advance_time false");
			server.runCommand("gamerule advance_weather false");
			server.runCommand("gamerule spawn_mobs false");
			server.runCommand("gamemode spectator @a");

			// Find a beach with open sea to the east or west (rainbows sit east or west, opposite the sun).
			int[] view = server.computeOnServer(GalleryCapture::findCoast);
			int x = view[0], y = view[1], z = view[2], seaSide = view[3];
			boolean morning = seaSide < 0; // sea to the west: morning sun in the east puts the rainbow over the sea
			float yaw = seaSide < 0 ? 90f : -90f;
			log("Coast at " + x + " " + y + " " + z + ", sea to the " + (seaSide < 0 ? "west" : "east"));

			server.runCommand("time set " + (morning ? 500 : 11500));
			context.runOnClient(mc -> {
				mc.options.fov().set(100);
				mc.options.renderDistance().set(12);
				if (!mc.gui.hud.isHidden()) {
					mc.gui.hud.toggle();
				}
				RainbowsConfig.get().naturalRainbows = false;
			});
			teleport(server, x, y, z, yaw, -24f);
			context.waitTicks(400);

			if ("showcase".equals(System.getenv("RAINBOWS_GALLERY_ONLY"))) {
				new ShowcaseCapture(context, server, out, view, 63).run();
				return;
			}
			if ("shaders".equals(System.getenv("RAINBOWS_GALLERY_ONLY"))) {
				// Quick look at how the rainbow and its clouds come out with a shader pack on.
				// The pack (a zip in RAINBOWS_SHADER_PACK) is copied in and turned on through Iris, found by reflection.
				if (System.getenv("RAINBOWS_SHADER_PACK") != null) context.runOnClient(mc -> {
					try {
						Path pack = Path.of(System.getenv("RAINBOWS_SHADER_PACK"));
						Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
						Path packs = (Path) iris.getMethod("getShaderpacksDirectory").invoke(null);
						Files.createDirectories(packs);
						Files.copy(pack, packs.resolve(pack.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
						Object config = iris.getMethod("getIrisConfig").invoke(null);
						config.getClass().getMethod("setShaderPackName", String.class).invoke(config, pack.getFileName().toString());
						config.getClass().getMethod("setShadersEnabled", boolean.class).invoke(config, true);
						config.getClass().getMethod("save").invoke(config);
						iris.getMethod("reload").invoke(null);
					} catch (Exception e) {
						throw new RuntimeException(e);
					}
				});
				context.waitTicks(100);
				afterStorm(server);
				spawn(Rainbow.Kind.DOUBLE);
				context.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + 12);
				shot("shader_rainbow");
				Vector3f foot = context.computeOnClient(mc -> RainbowRenderer.arcDirection(0f, 0.75));
				if (foot != null) {
					float fyaw = (float) Math.toDegrees(Math.atan2(-foot.x, foot.z));
					float fpitch = (float) -Math.toDegrees(Math.asin(foot.y)) - 3f;
					context.runOnClient(mc -> mc.options.fov().set(40));
					teleport(server, x, y, z, fyaw, fpitch);
					context.waitTicks(4);
					shot("shader_cloud");
					context.runOnClient(mc -> mc.options.fov().set(100));
				}
				// The leprechaun pig mid-run, then a rainbow late in the day, when its clouds are at their darkest.
				teleport(server, x, y, z, yaw, -24f);
				afterStorm(server);
				spawn(Rainbow.Kind.PIG);
				context.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + Rainbow.PIG_DELAY + Rainbow.PIG_EMERGE + Rainbow.PIG_RUN / 2);
				shot("shader_pig");
				server.runCommand("time set " + (morning ? 23300 : 12300));
				afterStorm(server);
				spawn(Rainbow.Kind.DOUBLE);
				context.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + 12);
				shot("shader_dusk");
				return;
			}
			if ("settings".equals(System.getenv("RAINBOWS_GALLERY_ONLY"))) {
				// The settings screen at a real window size, over a rainbow, with the mouse out of the way.
				afterStorm(server);
				spawn(Rainbow.Kind.DOUBLE);
				context.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + 12);
				context.runOnClient(mc -> RainbowsConfig.get().naturalRainbows = true);
				context.setScreen(() -> new RainbowsSettingsScreen(null));
				context.getInput().setCursorPos(2, 2);
				context.waitTicks(10);
				ctx.takeScreenshot(TestScreenshotOptions.of("10_settings").withDestinationDir(out).disableCounterPrefix());
				context.setScreen(() -> null);
				return;
			}
			shot("00_scene_check");

			// A real thunderstorm passing, so rainbows have their vivid just-after-the-storm look.
			afterStorm(server);

			// ---- Hero shot and the growing animation
			Rainbow hero = spawnNormal();
			frames("grow", 0, 216, 3);
			shot("01_rainbow");
			// Same rainbow looking a little lower, with its reflection on the sea.
			teleport(server, x, y, z, yaw, -12f);
			context.waitTicks(2);
			shot("02_reflection");
			teleport(server, x, y, z, yaw, -24f);
			context.waitTicks(2);

			// ---- Exit animation of the same rainbow
			context.runOnClient(mc -> hero.beginExit());
			frames("exit", 0, Rainbow.RETRACT + Rainbow.CLOUDS_OUT, 4);

			// ---- Each kind
			still("03_double", Rainbow.Kind.DOUBLE);
			still("04_giant", Rainbow.Kind.GIANT);
			still("05_small", Rainbow.Kind.SMALL);
			afterStorm(server);
			still("06_half", Rainbow.Kind.HALF);
			still("07_quarter", Rainbow.Kind.QUARTER);
			still("08_onecloud", Rainbow.Kind.ONE_CLOUD);

			// ---- The leprechaun pig: its whole run, then a close-up of the wave
			afterStorm(server);
			spawn(Rainbow.Kind.PIG);
			int pigStart = Rainbow.CLOUDS_IN + Rainbow.GROW + Rainbow.PIG_DELAY;
			context.waitTicks(pigStart - 4);
			int runEnd = Rainbow.PIG_EMERGE + Rainbow.PIG_RUN + Rainbow.PIG_JUMP;
			frames("pig", 0, runEnd + 10, 2);
			// Close-up on the far cloud where it waves.
			Vector3f landing = context.computeOnClient(mc -> RainbowRenderer.arcDirection(1f, 0.75));
			if (landing != null) {
				float lyaw = (float) Math.toDegrees(Math.atan2(-landing.x, landing.z));
				float lpitch = (float) -Math.toDegrees(Math.asin(landing.y)) - 3f;
				context.runOnClient(mc -> mc.options.fov().set(30));
				teleport(server, x, y, z, lyaw, lpitch);
				context.waitTicks(2);
				frames("wave", 0, 60, 2);
				shot("09_pig_wave");
				context.runOnClient(mc -> mc.options.fov().set(100));
				teleport(server, x, y, z, yaw, -24f);
			}

			// ---- Settings screen over the world
			context.runOnClient(mc -> {
				RainbowManager.clear();
				mc.gui.hud.toggle();
			});
			context.setScreen(() -> new RainbowsSettingsScreen(null));
			context.waitTicks(10);
			shot("10_settings");
			context.setScreen(() -> null);
		}
	}

	private void afterStorm(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
		server.runCommand("weather thunder");
		ctx.waitFor(mc -> mc.level != null && mc.level.getThunderLevel(1f) > 0.9f && mc.level.getRainLevel(1f) > 0.9f, 1200);
		ctx.waitTicks(5);
		server.runCommand("weather clear");
		ctx.waitFor(mc -> mc.level != null && mc.level.getRainLevel(1f) < 0.05f, 1200);
		ctx.waitTicks(5);
	}

	private Rainbow spawn(Rainbow.Kind kind) {
		return ctx.computeOnClient(mc -> RainbowManager.spawn(kind, 20 * 120, true));
	}

	/** A plain single-band rainbow with some twinkle, for the hero shot. */
	private Rainbow spawnNormal() {
		return ctx.computeOnClient(mc -> {
			for (int i = 0; i < 50; i++) {
				Rainbow r = RainbowManager.spawn(Rainbow.Kind.NORMAL, 20 * 120, true);
				if (!r.secondBow && r.sparkles != null) {
					return r;
				}
			}
			return RainbowManager.active();
		});
	}

	private void still(String name, Rainbow.Kind kind) {
		spawn(kind);
		ctx.waitTicks(Rainbow.CLOUDS_IN + Rainbow.GROW + 12);
		shot(name);
	}

	private void frames(String name, int from, int to, int step) {
		Path dir = out.resolve(name);
		try {
			Files.createDirectories(dir);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		int n = 0;
		for (int t = from; t <= to; t += step) {
			ctx.takeScreenshot(TestScreenshotOptions.of(String.format(Locale.ROOT, "%04d", n++))
					.withSize(W, H).withDestinationDir(dir).disableCounterPrefix());
			ctx.waitTicks(step);
		}
	}

	private void shot(String name) {
		ctx.takeScreenshot(TestScreenshotOptions.of(name).withSize(W, H).withDestinationDir(out).disableCounterPrefix());
	}

	private void teleport(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server, int x, int y, int z,
						  float yaw, float pitch) {
		server.runCommand(String.format(Locale.ROOT, "tp @a %d.5 %d %d.5 %.1f %.1f", x, y, z, yaw, pitch));
	}

	private static void log(String s) {
		System.out.println("[gallery] " + s);
	}

	/** Returns {x, eyeY, z, seaSide} for a spot on a coast with the sea stretching east (+1) or west (-1). */
	private static int[] findCoast(net.minecraft.server.MinecraftServer server) {
		ServerLevel level = server.overworld();
		int sea = level.getSeaLevel() - 1;
		BlockPos best = null;
		int bestSide = -1;
		int bestScore = -1;
		for (int attempt = 0; attempt < 8 && bestScore < 14; attempt++) {
			BlockPos origin = new BlockPos(attempt * 700 - 2400, 64, (attempt % 3) * 500 - 500);
			Pair<BlockPos, Holder<Biome>> found = level.findClosestBiome3d(
					h -> h.is(Biomes.BEACH), origin, 3000, 32, 64);
			if (found == null) {
				continue;
			}
			BlockPos beach = found.getFirst();
			for (int side : new int[] {-1, 1}) {
				int water = 0, land = 0;
				for (int d = 6; d <= 96; d += 6) {
					BlockPos p = new BlockPos(beach.getX() + side * d, sea, beach.getZ());
					if (level.getFluidState(p).is(FluidTags.WATER)) {
						water++;
					}
					BlockPos q = new BlockPos(beach.getX() - side * d, sea, beach.getZ());
					if (!level.getFluidState(q).is(FluidTags.WATER)) {
						land++;
					}
				}
				int score = water + Math.min(land, 4);
				if (score > bestScore) {
					bestScore = score;
					best = beach;
					bestSide = side;
				}
			}
		}
		if (best == null) {
			best = new BlockPos(0, 64, 0);
		}
		// Stand a little inland from the beach, looking out to sea.
		int x = best.getX() - bestSide * 10, z = best.getZ();
		int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
		return new int[] {x, Math.max(ground, level.getSeaLevel()) + 4, z, bestSide};
	}
}
