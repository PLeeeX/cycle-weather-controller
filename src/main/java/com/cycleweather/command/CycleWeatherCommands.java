package com.cycleweather.command;

import com.cycleweather.CycleWeatherMod;
import com.cycleweather.config.ConfigOperationResult;
import com.cycleweather.config.ConfigValidator;
import com.cycleweather.config.CycleWeatherConfig;
import com.cycleweather.config.CycleWeatherConfigManager;
import com.cycleweather.core.CycleRateCalculator;
import com.cycleweather.core.DayCycleController;
import com.cycleweather.core.WeatherLotteryController;
import com.cycleweather.core.WeatherLotterySnapshot;
import com.cycleweather.core.WeatherOutcome;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Registers OP-only Brigadier commands:
 * - /cycle ratio <dayWeight> <nightWeight>
 * - /cycle config reload
 * - /cycle debug status
 * - /weatherweight ratio <clearWeight> <badWeatherWeight>
 * - /weatherweight storm <rainWeight> <thunderWeight>
 * - /weatherweight cooldown <enabled> [segments]
 */
public final class CycleWeatherCommands {
	private static CompletableFuture<Suggestions> suggestValues(List<String> values, SuggestionsBuilder builder) {
		String remaining = builder.getRemainingLowerCase();
		for (String value : values) {
			if (value.toLowerCase(Locale.ROOT).startsWith(remaining)) {
				builder.suggest(value);
			}
		}
		return builder.buildFuture();
	}

	@SuppressWarnings("unchecked")
	public static SuggestionProvider<CommandSourceStack> literalSuggestions(String... values) {
		try {
			Class<?> cls = Class.forName("net.minecraft.commands.suggestions.SuggestLiteralString");
			Method factory = cls.getMethod("suggestLiteral", String[].class);
			Object created = factory.invoke(null, (Object) values);
			if (created instanceof SuggestionProvider<?>) {
				return (SuggestionProvider<CommandSourceStack>) created;
			}
		} catch (ClassNotFoundException ignored) {
			// Minecraft 26.1-26.3 uses Brigadier SuggestionProvider lambda directly
		} catch (ReflectiveOperationException ex) {
			CycleWeatherMod.LOGGER.warn(
				"Failed to resolve MC 26.4+ SuggestLiteralString; falling back to Brigadier suggestions.",
				ex
			);
		}
		List<String> list = List.of(values);
		return (ctx, builder) -> suggestValues(list, builder);
	}

	private CycleWeatherCommands() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register(CycleWeatherCommands::registerCommands);
	}

	public static boolean hasOperatorPermission(CommandSourceStack source) {
		return source != null && hasOperatorPermission(source.permissions());
	}

	public static boolean hasOperatorPermission(PermissionSet permissions) {
		return permissions != null && permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	@SuppressWarnings("unchecked")
	private static <T> ArgumentType<T> resolveSerializableArgument(
		String mc264ClassName,
		String factoryMethodName,
		Supplier<ArgumentType<T>> brigadierFallback
	) {
		try {
			Class<?> argClass = Class.forName(mc264ClassName);
			Method factory = argClass.getMethod(factoryMethodName);
			Object created = factory.invoke(null);
			if (created instanceof ArgumentType<?>) {
				return (ArgumentType<T>) created;
			}
		} catch (ClassNotFoundException ignored) {
			// Minecraft 26.1-26.3 uses raw Brigadier ArgumentType directly
		} catch (ReflectiveOperationException ex) {
			CycleWeatherMod.LOGGER.warn(
				"Failed to resolve MC 26.4+ SerializableArgument {}.{}(); falling back to Brigadier argument.",
				mc264ClassName,
				factoryMethodName,
				ex
			);
		}
		return brigadierFallback.get();
	}

	public static ArgumentType<String> wordArgument() {
		return resolveSerializableArgument(
			"net.minecraft.commands.arguments.StringArgument",
			"word",
			StringArgumentType::word
		);
	}

	public static ArgumentType<Boolean> boolArgument() {
		return resolveSerializableArgument(
			"net.minecraft.commands.arguments.BooleanArgument",
			"bool",
			BoolArgumentType::bool
		);
	}

	public static ArgumentType<Integer> integerArgument() {
		return resolveSerializableArgument(
			"net.minecraft.commands.arguments.IntegerArgument",
			"integer",
			IntegerArgumentType::integer
		);
	}

	public static void registerCommands(
		CommandDispatcher<CommandSourceStack> dispatcher,
		CommandBuildContext registryAccess,
		Commands.CommandSelection environment
	) {
		if (dispatcher == null) {
			return;
		}
		PermissionCheck opCheck = new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER);
		SuggestionProvider<CommandSourceStack> cycleWeightSuggestions = literalSuggestions("1", "2", "3", "4", "6", "5");
		SuggestionProvider<CommandSourceStack> weatherStage1Suggestions = literalSuggestions("8", "2", "7", "3", "9", "1");
		SuggestionProvider<CommandSourceStack> weatherStage2Suggestions = literalSuggestions("3", "1", "4", "2", "5");

		dispatcher.register(
			Commands.literal("cycle")
				.requires(Commands.hasPermission(opCheck))
				.then(Commands.literal("ratio")
					.then(Commands.argument("dayWeight", wordArgument())
						.suggests(cycleWeightSuggestions)
						.then(Commands.argument("nightWeight", wordArgument())
							.suggests(cycleWeightSuggestions)
							.executes(ctx -> executeCycleRatio(
								ctx.getSource(),
								StringArgumentType.getString(ctx, "dayWeight"),
								StringArgumentType.getString(ctx, "nightWeight")
							)))))
				.then(Commands.literal("config")
					.then(Commands.literal("reload")
						.executes(ctx -> executeConfigReload(ctx.getSource()))))
				.then(Commands.literal("debug")
					.then(Commands.literal("status")
						.executes(ctx -> executeDebugStatus(ctx.getSource()))))
		);

		dispatcher.register(
			Commands.literal("weatherweight")
				.requires(Commands.hasPermission(opCheck))
				.then(Commands.literal("ratio")
					.then(Commands.argument("clearWeight", wordArgument())
						.suggests(weatherStage1Suggestions)
						.then(Commands.argument("badWeatherWeight", wordArgument())
							.suggests(weatherStage1Suggestions)
							.executes(ctx -> executeWeatherStage1(
								ctx.getSource(),
								StringArgumentType.getString(ctx, "clearWeight"),
								StringArgumentType.getString(ctx, "badWeatherWeight")
							)))))
				.then(Commands.literal("storm")
					.then(Commands.argument("rainWeight", wordArgument())
						.suggests(weatherStage2Suggestions)
						.then(Commands.argument("thunderWeight", wordArgument())
							.suggests(weatherStage2Suggestions)
							.executes(ctx -> executeWeatherStage2(
								ctx.getSource(),
								StringArgumentType.getString(ctx, "rainWeight"),
								StringArgumentType.getString(ctx, "thunderWeight")
							)))))
				.then(Commands.literal("cooldown")
					.then(Commands.argument("enabled", boolArgument())
						.executes(ctx -> executeWeatherCooldown(
							ctx.getSource(),
							BoolArgumentType.getBool(ctx, "enabled"),
							null
						))
						.then(Commands.argument("segments", integerArgument())
							.executes(ctx -> executeWeatherCooldown(
								ctx.getSource(),
								BoolArgumentType.getBool(ctx, "enabled"),
								IntegerArgumentType.getInteger(ctx, "segments")
							)))))
		);
		CycleWeatherMod.LOGGER.info(
			"Registered OP-only /cycle and /weatherweight commands (environment={}).",
			environment
		);
	}

	private static final String VALIDATION_ERROR_FALLBACK =
		"[CycleWeather] Invalid input: %s (previous valid config and backup preserved).";

	private static int executeCycleRatio(CommandSourceStack source, String dayRaw, String nightRaw) {
		ConfigValidator.ParsedNumber dayParsed = ConfigValidator.parseFinitePositiveDouble(dayRaw, "dayWeight");
		if (!dayParsed.valid()) {
			CycleWeatherConfigManager.recordRejection("Cycle ratio rejected: " + dayParsed.reason());
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, dayParsed.reason()));
			return 0;
		}
		ConfigValidator.ParsedNumber nightParsed = ConfigValidator.parseFinitePositiveDouble(nightRaw, "nightWeight");
		if (!nightParsed.valid()) {
			CycleWeatherConfigManager.recordRejection("Cycle ratio rejected: " + nightParsed.reason());
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, nightParsed.reason()));
			return 0;
		}

		ConfigOperationResult result = CycleWeatherConfigManager.updateCycleRatio(dayParsed.value(), nightParsed.value());
		if (!result.success()) {
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, result.message()));
			return 0;
		}

		// Sync new rate immediately while strictly preserving the fractional tick accumulator
		DayCycleController.syncRateAfterConfigChange(source.getServer());
		CycleWeatherConfig cfg = result.activeConfig();
		double targetDay = CycleRateCalculator.targetDayRealTicks(cfg.dayWeight, cfg.nightWeight);
		double targetNight = CycleRateCalculator.targetNightRealTicks(cfg.dayWeight, cfg.nightWeight);
		double acc = DayCycleController.getFractionalAccumulator();

		source.sendSuccess(
			() -> Component.translatableWithFallback(
				"command.cycleweather.cycle_ratio_updated",
				"[CycleWeather] Day/Night ratio set to %s:%s (Day=%st, Night=%st, Sunset/Sunrise=1000t fixed, Total=24000t; accumulator preserved=%s).",
				ConfigValidator.formatNumber(cfg.dayWeight),
				ConfigValidator.formatNumber(cfg.nightWeight),
				formatFixed(targetDay, 1),
				formatFixed(targetNight, 1),
				formatFixed(acc, 6)
			),
			true
		);
		return 1;
	}

	private static int executeWeatherStage1(CommandSourceStack source, String clearRaw, String badRaw) {
		ConfigValidator.ParsedNumber clearParsed = ConfigValidator.parseFinitePositiveDouble(clearRaw, "clearWeight");
		if (!clearParsed.valid()) {
			CycleWeatherConfigManager.recordRejection("Weather Stage 1 ratio rejected: " + clearParsed.reason());
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, clearParsed.reason()));
			return 0;
		}
		ConfigValidator.ParsedNumber badParsed = ConfigValidator.parseFinitePositiveDouble(badRaw, "badWeatherWeight");
		if (!badParsed.valid()) {
			CycleWeatherConfigManager.recordRejection("Weather Stage 1 ratio rejected: " + badParsed.reason());
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, badParsed.reason()));
			return 0;
		}

		ConfigOperationResult result = CycleWeatherConfigManager.updateWeatherStage1Ratio(clearParsed.value(), badParsed.value());
		if (!result.success()) {
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, result.message()));
			return 0;
		}

		CycleWeatherConfig cfg = result.activeConfig();
		double clearPct = (cfg.clearWeight / (cfg.clearWeight + cfg.badWeatherWeight)) * 100.0D;
		double badPct = 100.0D - clearPct;

		source.sendSuccess(
			() -> Component.translatableWithFallback(
				"command.cycleweather.weather_ratio_updated",
				"[CycleWeather] Weather Stage 1 (Clear:Bad) ratio set to %s:%s (Clear=%s%%, Bad=%s%%).",
				ConfigValidator.formatNumber(cfg.clearWeight),
				ConfigValidator.formatNumber(cfg.badWeatherWeight),
				formatFixed(clearPct, 1),
				formatFixed(badPct, 1)
			),
			true
		);
		return 1;
	}

	private static int executeWeatherStage2(CommandSourceStack source, String rainRaw, String thunderRaw) {
		ConfigValidator.ParsedNumber rainParsed = ConfigValidator.parseFinitePositiveDouble(rainRaw, "rainWeight");
		if (!rainParsed.valid()) {
			CycleWeatherConfigManager.recordRejection("Weather Stage 2 ratio rejected: " + rainParsed.reason());
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, rainParsed.reason()));
			return 0;
		}
		ConfigValidator.ParsedNumber thunderParsed = ConfigValidator.parseFinitePositiveDouble(thunderRaw, "thunderWeight");
		if (!thunderParsed.valid()) {
			CycleWeatherConfigManager.recordRejection("Weather Stage 2 ratio rejected: " + thunderParsed.reason());
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, thunderParsed.reason()));
			return 0;
		}

		ConfigOperationResult result = CycleWeatherConfigManager.updateWeatherStage2Ratio(rainParsed.value(), thunderParsed.value());
		if (!result.success()) {
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, result.message()));
			return 0;
		}

		CycleWeatherConfig cfg = result.activeConfig();
		double rainPct = (cfg.rainWeight / (cfg.rainWeight + cfg.thunderWeight)) * 100.0D;
		double thunderPct = 100.0D - rainPct;

		source.sendSuccess(
			() -> Component.translatableWithFallback(
				"command.cycleweather.storm_ratio_updated",
				"[CycleWeather] Weather Stage 2 (Rain:Thunder) ratio set to %s:%s (Rain=%s%%, Thunder=%s%% of bad weather).",
				ConfigValidator.formatNumber(cfg.rainWeight),
				ConfigValidator.formatNumber(cfg.thunderWeight),
				formatFixed(rainPct, 1),
				formatFixed(thunderPct, 1)
			),
			true
		);
		return 1;
	}

	private static int executeWeatherCooldown(CommandSourceStack source, boolean enabled, Integer segments) {
		ConfigOperationResult result = CycleWeatherConfigManager.updateThunderCooldown(enabled, segments);
		if (!result.success()) {
			source.sendFailure(Component.translatableWithFallback("command.cycleweather.validation_error", VALIDATION_ERROR_FALLBACK, result.message()));
			return 0;
		}

		CycleWeatherConfig cfg = result.activeConfig();
		source.sendSuccess(
			() -> Component.translatableWithFallback(
				"command.cycleweather.cooldown_updated",
				"[CycleWeather] Thunder cooldown/consecutive suppression set to %s (cooldown segments=%s).",
				flagText(cfg.thunderCooldownEnabled),
				cfg.thunderCooldownSegments
			),
			true
		);
		return 1;
	}

	private static int executeConfigReload(CommandSourceStack source) {
		ConfigOperationResult result = CycleWeatherConfigManager.reload();
		if (!result.success()) {
			source.sendFailure(Component.translatableWithFallback(
				"command.cycleweather.reload_failed",
				"[CycleWeather] Config reload rejected: %s (previous valid config and backup preserved).",
				result.message()
			));
			return 0;
		}

		// Apply reloaded cycle ratio without resetting fractional tick accumulator
		DayCycleController.syncRateAfterConfigChange(source.getServer());
		source.sendSuccess(
			() -> Component.translatableWithFallback(
				"command.cycleweather.reloaded",
				"[CycleWeather] Reloaded valid config from %s (fractional accumulator preserved=%s).",
				CycleWeatherConfigManager.getConfigPath().toString(),
				formatFixed(DayCycleController.getFractionalAccumulator(), 6)
			),
			true
		);
		return 1;
	}

	private static int executeDebugStatus(CommandSourceStack source) {
		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		DayCycleController.CycleStatusSnapshot cycle = DayCycleController.captureStatus(source.getServer());
		WeatherLotterySnapshot weather = WeatherLotteryController.getLastSnapshot();
		CycleWeatherConfigManager.DiagnosticState configDiag = CycleWeatherConfigManager.getDiagnosticState();

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.header",
			"=== Cycle & Weather Ratio Controller Debug Status ==="
		), false);

		// 1. Current cycle phase & tick position
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.phase",
			"Phase: %s (timeOfDay=%s/24000, totalTicks=%s, advanceTime=%s, paused=%s)",
			Component.translatableWithFallback(cycle.currentPhase().translationKey(), cycle.currentPhase().displayName()),
			cycle.timeOfDay(),
			cycle.totalTicks(),
			flagText(cycle.advanceTimeEnabled()),
			flagText(cycle.clockPaused())
		), false);

		// 2. Fractional tick accumulator & current rate
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.accumulator",
			"Fractional Accumulator: %s | Active Rate: %s clock-ticks/tick",
			formatFixed(cycle.fractionalAccumulator(), 6),
			formatFixed(cycle.currentPhaseRate(), 4)
		), false);

		// 3. Active Day/Night ratio & total-preserving budget breakdown
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.cycle_ratios",
			"Day/Night Ratio: %s:%s | Day=%st (rate=%s), Night=%st (rate=%s), Sunset=1000t, Sunrise=1000t (Total=24000t)",
			ConfigValidator.formatNumber(cfg.dayWeight),
			ConfigValidator.formatNumber(cfg.nightWeight),
			formatFixed(cycle.targetDayRealTicks(), 1),
			formatFixed(cycle.dayRate(), 4),
			formatFixed(cycle.targetNightRealTicks(), 1),
			formatFixed(cycle.nightRate(), 4)
		), false);

		// 4. Active Weather Stage 1 / Stage 2 weights & Thunder Cooldown
		double clearPct = (cfg.clearWeight / (cfg.clearWeight + cfg.badWeatherWeight)) * 100.0D;
		double badPct = 100.0D - clearPct;
		double rainPct = (cfg.rainWeight / (cfg.rainWeight + cfg.thunderWeight)) * 100.0D;
		double thunderPct = 100.0D - rainPct;
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.weather_ratios",
			"Weather Weights: Stage1 Clear:Bad=%s:%s (%s%%/%s%%) | Stage2 Rain:Thunder=%s:%s (%s%%/%s%%)",
			ConfigValidator.formatNumber(cfg.clearWeight),
			ConfigValidator.formatNumber(cfg.badWeatherWeight),
			formatFixed(clearPct, 1),
			formatFixed(badPct, 1),
			ConfigValidator.formatNumber(cfg.rainWeight),
			ConfigValidator.formatNumber(cfg.thunderWeight),
			formatFixed(rainPct, 1),
			formatFixed(thunderPct, 1)
		), false);

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.cooldown",
			"Thunder Cooldown: %s (configured=%s segments, remaining=%s)",
			flagText(cfg.thunderCooldownEnabled),
			cfg.thunderCooldownSegments,
			WeatherLotteryController.getRemainingThunderCooldownSegments()
		), false);

		// 5. Most recent two-stage weather lottery result
		if (!weather.hasRolled()) {
			source.sendSuccess(() -> Component.translatableWithFallback(
				"command.cycleweather.debug.weather_none",
				"Last Weather Lottery: No roll recorded yet since server start."
			), false);
		} else {
			String stage2RollText = weather.stage2RawResult() == WeatherOutcome.Stage2Result.NOT_APPLICABLE
				? "N/A"
				: formatFixed(weather.stage2RollValue(), 4) + "/" + formatFixed(weather.stage2RainThreshold(), 4);
			source.sendSuccess(() -> Component.translatableWithFallback(
				"command.cycleweather.debug.weather_last",
				"Last Weather Lottery (#%s): Stage1=%s (u=%s/%s) | Stage2=%s (u=%s) -> Final=%s | Thunder Suppressed=%s | Duration=%st",
				weather.rollSequence(),
				Component.translatableWithFallback(weather.stage1Result().translationKey(), weather.stage1Result().label()),
				formatFixed(weather.stage1RollValue(), 4),
				formatFixed(weather.stage1ClearThreshold(), 4),
				Component.translatableWithFallback(weather.stage2RawResult().translationKey(), weather.stage2RawResult().label()),
				stage2RollText,
				Component.translatableWithFallback(weather.finalWeather().translationKey(), weather.finalWeather().label()),
				yesNoText(weather.thunderSuppressed()),
				weather.assignedDurationTicks()
			), false);
		}

		// 6. Backup & validation state
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.cycleweather.debug.config_state",
			"Config Status: %s | Backup Exists=%s | Rejected Inputs=%s | Last=%s",
			configDiag.lastValidationPassed()
				? Component.translatableWithFallback("command.cycleweather.valid", "VALID")
				: Component.translatableWithFallback("command.cycleweather.rejected", "REJECTED (Preserved)"),
			yesNoText(configDiag.backupFileExists()),
			configDiag.rejectedOperationCount(),
			configDiag.lastValidationMessage()
		), false);

		return 1;
	}

	private static Component flagText(boolean value) {
		return value
			? Component.translatableWithFallback("command.cycleweather.enabled", "ON")
			: Component.translatableWithFallback("command.cycleweather.disabled", "OFF");
	}

	private static Component yesNoText(boolean value) {
		return value
			? Component.translatableWithFallback("command.cycleweather.yes", "Yes")
			: Component.translatableWithFallback("command.cycleweather.no", "No");
	}

	private static String formatFixed(double value, int decimals) {
		if (!Double.isFinite(value)) {
			return Double.toString(value);
		}
		return String.format(Locale.ROOT, "%." + decimals + "f", value);
	}
}
