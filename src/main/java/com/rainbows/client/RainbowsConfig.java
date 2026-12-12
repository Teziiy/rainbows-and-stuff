package com.rainbows.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/** Player settings, saved to config/rainbows.json. */
public final class RainbowsConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("rainbows.json");

	private static RainbowsConfig instance = new RainbowsConfig();

	/** Whether rainbows appear on their own (the /rainbow command always works). */
	public boolean naturalRainbows = true;
	/** Multiplies how often natural rainbows appear: 0.25 = much rarer, 4 = four times as often. */
	public double frequency = 1.0;
	/** Multiplies the size of every rainbow. */
	public double size = 1.0;
	/** Multiplies how bright the bands are. */
	public double brightness = 1.0;

	public boolean sparkles = true;
	public boolean weatherVividness = true;
	public boolean pigTrail = true;
	public boolean reflections = true;

	/** Which kinds can appear naturally. */
	public Set<Rainbow.Kind> enabledKinds = EnumSet.allOf(Rainbow.Kind.class);

	public static RainbowsConfig get() {
		return instance;
	}

	public boolean kindEnabled(Rainbow.Kind kind) {
		return enabledKinds == null || enabledKinds.contains(kind);
	}

	public static void load() {
		if (!Files.exists(FILE)) {
			save();
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			RainbowsConfig loaded = GSON.fromJson(reader, RainbowsConfig.class);
			if (loaded != null) {
				loaded.frequency = Math.clamp(loaded.frequency, 0.25, 4.0);
				loaded.size = Math.clamp(loaded.size, 0.7, 1.3);
				loaded.brightness = Math.clamp(loaded.brightness, 0.4, 1.6);
				if (loaded.enabledKinds == null) {
					loaded.enabledKinds = EnumSet.allOf(Rainbow.Kind.class);
				} else {
					loaded.enabledKinds.remove(null);
					loaded.enabledKinds = loaded.enabledKinds.isEmpty() ? EnumSet.noneOf(Rainbow.Kind.class) : EnumSet.copyOf(loaded.enabledKinds);
				}
				instance = loaded;
			}
		} catch (Exception e) {
			RainbowsClient.LOGGER.warn("Couldn't read {}, using default settings", FILE, e);
		}
	}

	public static void save() {
		try {
			Files.createDirectories(FILE.getParent());
			try (Writer writer = Files.newBufferedWriter(FILE)) {
				GSON.toJson(instance, writer);
			}
		} catch (Exception e) {
			RainbowsClient.LOGGER.warn("Couldn't save {}", FILE, e);
		}
	}
}
