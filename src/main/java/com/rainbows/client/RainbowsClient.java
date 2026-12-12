package com.rainbows.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Commands (all client-side, so they work on any server):
 *   /rainbow                    - a random kind of rainbow, using the natural rarities
 *   /rainbow <seconds>          - the same, staying up for that long
 *   /rainbow <kind> [seconds]   - normal, double, small, giant, half, quarter, onecloud, pig
 *   /rainbow clear              - send the current rainbow away
 *   /rainbow settings           - open the settings screen
 */
public final class RainbowsClient implements ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("rainbows");
	private static final int DEFAULT_SECONDS = 60;

	/** The chat screen closes after a command runs, so the settings screen opens on the next tick instead. */
	private static boolean openSettings;

	@Override
	public void onInitializeClient() {
		RainbowsConfig.load();
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (openSettings) {
				openSettings = false;
				mc.gui.setScreen(new RainbowsSettingsScreen(null));
			}
			RainbowManager.tick(mc);
		});
		LevelRenderEvents.COLLECT_SUBMITS.register(RainbowRenderer::submit);

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
			LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal("rainbow")
					.executes(ctx -> summon(ctx, null, DEFAULT_SECONDS))
					.then(ClientCommands.argument("seconds", IntegerArgumentType.integer(5, 3600))
							.executes(ctx -> summon(ctx, null, IntegerArgumentType.getInteger(ctx, "seconds"))))
					.then(ClientCommands.literal("settings").executes(ctx -> {
							openSettings = true;
							return 1;
						}))
						.then(ClientCommands.literal("clear").executes(ctx -> {
						boolean had = RainbowManager.clear();
						ctx.getSource().sendFeedback(Component.literal(had
								? "§dThe rainbow is fading back into its cloud..."
								: "§7There's no rainbow in the sky right now."));
						return had ? 1 : 0;
					}));
			for (Rainbow.Kind kind : Rainbow.Kind.values()) {
				root.then(ClientCommands.literal(kind.id)
						.executes(ctx -> summon(ctx, kind, DEFAULT_SECONDS))
						.then(ClientCommands.argument("seconds", IntegerArgumentType.integer(5, 3600))
								.executes(ctx -> summon(ctx, kind, IntegerArgumentType.getInteger(ctx, "seconds")))));
			}
			dispatcher.register(root);
		});
	}

	private static int summon(CommandContext<FabricClientCommandSource> ctx, Rainbow.Kind kind, int seconds) {
		FabricClientCommandSource source = ctx.getSource();
		if (!source.getLevel().dimension().equals(Level.OVERWORLD)) {
			source.sendError(Component.literal("Rainbows only appear in the Overworld sky."));
			return 0;
		}
		if (kind == null) {
			kind = RainbowManager.randomKind();
		}
		Rainbow rainbow = RainbowManager.spawn(kind, seconds * 20, true);

		String where = RainbowRenderer.rainbowCompassDirection();
		String message = switch (kind) {
			case PIG -> "§aA rainbow is forming in the " + where + "... and something's riding it! §7(watch for the pig)";
			default -> "§dA " + describe(rainbow) + " is forming in the " + where + " - turn your back to the sun!";
		};
		source.sendFeedback(Component.literal(message));
		if (!RainbowManager.sunIsRight(RainbowRenderer.sunElevationDegrees())) {
			source.sendFeedback(Component.literal("§7(The sun isn't in the right spot for a real rainbow right now, "
					+ "so this one is placed as if it were.)"));
		}
		return 1;
	}

	private static String describe(Rainbow rainbow) {
		String size = switch (rainbow.kind) {
			case SMALL -> "small rainbow";
			case GIANT -> "giant rainbow";
			case HALF -> "half rainbow";
			case QUARTER -> "quarter rainbow";
			case ONE_CLOUD -> "one-cloud rainbow";
			default -> "rainbow";
		};
		return rainbow.secondBow ? "double " + size : size;
	}
}
