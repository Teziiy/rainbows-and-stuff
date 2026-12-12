package com.rainbows.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

/**
 * Rainbows & Stuff settings: opened with /rainbow settings, or from Mod Menu. Built on the game's own scrolling
 * options list, so it looks like the vanilla settings screens and scrolls when it doesn't fit.
 */
public final class RainbowsSettingsScreen extends OptionsSubScreen {
	private static final int BUTTON_W = 150;

	public RainbowsSettingsScreen(Screen parent) {
		super(parent, Minecraft.getInstance().options, Component.literal("Rainbows & Stuff Settings"));
	}

	@Override
	protected void addOptions() {
		RainbowsConfig c = RainbowsConfig.get();

		list.addHeader(Component.literal("Rainbows"));
		list.addSmall(
				toggle("Natural rainbows", c.naturalRainbows, v -> c.naturalRainbows = v,
						"Rainbows appear on their own after rain, during showers and now and then. /rainbow always works."),
				new Slider("How often", 0.25, 4.0, c.frequency, v -> String.format("%.2gx", v), v -> c.frequency = v,
						"How often rainbows appear on their own."));
		list.addSmall(
				new Slider("Size", 0.7, 1.3, c.size, v -> Math.round(v * 100) + "%", v -> c.size = v,
						"How big rainbows are. Applies to new rainbows."),
				new Slider("Brightness", 0.4, 1.6, c.brightness, v -> Math.round(v * 100) + "%", v -> c.brightness = v,
						"How bright the colours are."));

		list.addHeader(Component.literal("Effects"));
		list.addSmall(
				toggle("Twinkling", c.sparkles, v -> c.sparkles = v,
						"Occasional glints of light in the bands (some rainbows never twinkle)."),
				toggle("Weather vividness", c.weatherVividness, v -> c.weatherVividness = v,
						"Vivid rainbows after thunderstorms, fainter ones from drizzle or distant showers."));
		list.addSmall(
				toggle("Water reflections", c.reflections, v -> c.reflections = v,
						"A faint mirrored rainbow on the sea when you're near the water."),
				toggle("Pig sparkle trail", c.pigTrail, v -> c.pigTrail = v,
						"The leprechaun pig leaves a trail of sparkles behind it."));

		list.addHeader(Component.literal("Which rainbows can appear"));
		List<AbstractWidget> kinds = new ArrayList<>();
		for (Rainbow.Kind kind : Rainbow.Kind.values()) {
			kinds.add(toggle(Rainbow.displayName(kind), c.kindEnabled(kind), v -> {
				if (v) {
					c.enabledKinds.add(kind);
				} else {
					c.enabledKinds.remove(kind);
				}
			}, "Whether this kind of rainbow can appear naturally. You can always summon it with /rainbow " + kind.id + "."));
		}
		list.addSmall(kinds);
	}

	private static AbstractWidget toggle(String label, boolean value, Consumer<Boolean> set, String tip) {
		return CycleButton.onOffBuilder(value)
				.withTooltip(v -> Tooltip.create(Component.literal(tip)))
				.create(0, 0, BUTTON_W, 20, Component.literal(label), (button, v) -> set.accept(v));
	}

	@Override
	public void removed() {
		// Nothing of the game's own options changes here; just save ours.
		RainbowsConfig.save();
		RainbowManager.settingsChanged();
	}

	private static final class Slider extends AbstractSliderButton {
		private final String label;
		private final double min, max;
		private final DoubleFunction<String> format;
		private final Consumer<Double> set;

		Slider(String label, double min, double max, double value, DoubleFunction<String> format, Consumer<Double> set,
			   String tip) {
			super(0, 0, BUTTON_W, 20, Component.empty(), (value - min) / (max - min));
			this.label = label;
			this.min = min;
			this.max = max;
			this.format = format;
			this.set = set;
			setTooltip(Tooltip.create(Component.literal(tip)));
			updateMessage();
		}

		private double current() {
			return min + (max - min) * value;
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(label + ": " + format.apply(current())));
		}

		@Override
		protected void applyValue() {
			set.accept(current());
		}
	}
}
