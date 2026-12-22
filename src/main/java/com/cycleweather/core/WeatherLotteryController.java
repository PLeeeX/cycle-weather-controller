package com.cycleweather.core;

import com.cycleweather.CycleWeatherMod;
import com.cycleweather.config.CycleWeatherConfig;
import com.cycleweather.config.CycleWeatherConfigManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.WeatherData;

/**
 * Logical-server two-stage weather lottery controller with optional thunderstorm cooldown/consecutive suppression.
 *
 * Stage 1: Clear vs Bad Weather (default 8:2)
 * Stage 2 (if Bad Weather): Rain vs Thunder (default 3:1)
 * Optional guard: when thunderCooldownEnabled is true (default OFF), a Thunder roll while cooldown > 0
 * is downgraded to Rain and recorded as suppressed for diagnostics.
 */
public final class WeatherLotteryController {
	private static long rollSequence = 0L;
	private static int remainingThunderCooldownSegments = 0;
	private static WeatherLotterySnapshot lastSnapshot = WeatherLotterySnapshot.empty();

	private WeatherLotteryController() {
	}

	/**
	 * Resets transient runtime state on server start/stop or test setup.
	 */
	public static synchronized void resetRuntimeState() {
		rollSequence = 0L;
		remainingThunderCooldownSegments = 0;
		lastSnapshot = WeatherLotterySnapshot.empty();
	}

	public static synchronized WeatherLotterySnapshot getLastSnapshot() {
		return lastSnapshot;
	}

	public static synchronized int getRemainingThunderCooldownSegments() {
		return remainingThunderCooldownSegments;
	}

	/**
	 * Advances weather segment timers for a ServerLevel when GameRules.ADVANCE_WEATHER is true.
	 * Respects explicit /weather clear <duration> via clearWeatherTime, and evaluates a two-stage lottery
	 * whenever a weather segment ends.
	 */
	public static synchronized void advanceWeatherTimers(ServerLevel level) {
		if (level == null || !level.canHaveWeather()) {
			return;
		}
		WeatherData weatherData = level.getWeatherData();
		if (weatherData == null) {
			return;
		}

		int clearTime = weatherData.getClearWeatherTime();
		if (clearTime > 0) {
			weatherData.setClearWeatherTime(clearTime - 1);
			weatherData.setRainTime(0);
			weatherData.setThunderTime(0);
			weatherData.setRaining(false);
			weatherData.setThundering(false);
			return;
		}

		int rainTime = weatherData.getRainTime();
		if (rainTime > 0) {
			int nextTime = rainTime - 1;
			weatherData.setRainTime(nextTime);
			weatherData.setThunderTime(nextTime);
			if (nextTime > 0) {
				return;
			}
		}

		// Segment expired (or newly initialized): evaluate two-stage weighted lottery
		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		RandomSource random = level.getRandom();
		double u1 = random.nextDouble();
		double u2 = random.nextDouble();
		int duration = sampleSegmentDuration(random, cfg);

		WeatherLotterySnapshot snapshot = evaluateTwoStageLottery(
			cfg,
			u1,
			u2,
			duration,
			level.getGameTime()
		);

		applyWeatherToData(weatherData, snapshot.finalWeather(), snapshot.assignedDurationTicks());

		CycleWeatherMod.LOGGER.debug(
			"Weather lottery #{} -> stage1={} (u1={}), stage2={} (u2={}), final={}, suppressed={}, cooldownLeft={}, duration={}t",
			snapshot.rollSequence(),
			snapshot.stage1Result(),
			String.format(java.util.Locale.ROOT, "%.4f", snapshot.stage1RollValue()),
			snapshot.stage2RawResult(),
			Double.isNaN(snapshot.stage2RollValue()) ? "N/A" : String.format(java.util.Locale.ROOT, "%.4f", snapshot.stage2RollValue()),
			snapshot.finalWeather(),
			snapshot.thunderSuppressed(),
			snapshot.remainingThunderCooldownSegments(),
			snapshot.assignedDurationTicks()
		);
	}

	/**
	 * Called after vanilla ServerLevel.resetWeatherCycle() (e.g. players wake up after sleeping in rain).
	 * Assigns a fresh clear weather segment so waking up does not immediately re-trigger rain on the very next tick.
	 */
	public static synchronized void onSleepWeatherReset(ServerLevel level) {
		if (level == null || !level.canHaveWeather()) {
			return;
		}
		WeatherData weatherData = level.getWeatherData();
		if (weatherData == null) {
			return;
		}
		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		int duration = sampleSegmentDuration(level.getRandom(), cfg);
		weatherData.setClearWeatherTime(0);
		weatherData.setRainTime(duration);
		weatherData.setThunderTime(duration);
		weatherData.setRaining(false);
		weatherData.setThundering(false);

		if (cfg.thunderCooldownEnabled && remainingThunderCooldownSegments > 0) {
			remainingThunderCooldownSegments--;
		}
	}

	/**
	 * Pure deterministic two-stage lottery evaluation (also callable directly from automated verification tests).
	 *
	 * @param cfg      active validated config
	 * @param u1       uniform random value in [0, 1) for Stage 1 (Clear vs Bad Weather)
	 * @param u2       uniform random value in [0, 1) for Stage 2 (Rain vs Thunder)
	 * @param duration segment duration in ticks
	 * @param gameTime current world gameTime
	 */
	public static synchronized WeatherLotterySnapshot evaluateTwoStageLottery(
		CycleWeatherConfig cfg,
		double u1,
		double u2,
		int duration,
		long gameTime
	) {
		double clearWeight = cfg.clearWeight;
		double badWeight = cfg.badWeatherWeight;
		double stage1Threshold = clearWeight / (clearWeight + badWeight);

		double rainWeight = cfg.rainWeight;
		double thunderWeight = cfg.thunderWeight;
		double stage2Threshold = rainWeight / (rainWeight + thunderWeight);

		boolean cooldownEnabled = cfg.thunderCooldownEnabled;
		if (!cooldownEnabled) {
			remainingThunderCooldownSegments = 0;
		}

		rollSequence++;

		WeatherOutcome.Stage1Result stage1Result;
		WeatherOutcome.Stage2Result stage2Raw;
		double recordedU2;
		WeatherOutcome.FinalWeather finalWeather;
		boolean suppressed = false;

		if (u1 < stage1Threshold) {
			stage1Result = WeatherOutcome.Stage1Result.CLEAR;
			stage2Raw = WeatherOutcome.Stage2Result.NOT_APPLICABLE;
			recordedU2 = Double.NaN;
			finalWeather = WeatherOutcome.FinalWeather.CLEAR;
			if (cooldownEnabled && remainingThunderCooldownSegments > 0) {
				remainingThunderCooldownSegments--;
			}
		} else {
			stage1Result = WeatherOutcome.Stage1Result.BAD_WEATHER;
			recordedU2 = u2;
			if (u2 < stage2Threshold) {
				stage2Raw = WeatherOutcome.Stage2Result.RAIN;
				finalWeather = WeatherOutcome.FinalWeather.RAIN;
				if (cooldownEnabled && remainingThunderCooldownSegments > 0) {
					remainingThunderCooldownSegments--;
				}
			} else {
				stage2Raw = WeatherOutcome.Stage2Result.THUNDER;
				if (cooldownEnabled && remainingThunderCooldownSegments > 0) {
					// Suppress consecutive/cooldown thunderstorm -> downgrade to Rain
					finalWeather = WeatherOutcome.FinalWeather.RAIN;
					suppressed = true;
					remainingThunderCooldownSegments--;
				} else {
					finalWeather = WeatherOutcome.FinalWeather.THUNDER;
					if (cooldownEnabled) {
						remainingThunderCooldownSegments = Math.max(1, cfg.thunderCooldownSegments);
					} else {
						remainingThunderCooldownSegments = 0;
					}
				}
			}
		}

		WeatherLotterySnapshot snapshot = new WeatherLotterySnapshot(
			true,
			rollSequence,
			gameTime,
			stage1Result,
			u1,
			stage1Threshold,
			clearWeight,
			badWeight,
			stage2Raw,
			recordedU2,
			stage2Threshold,
			rainWeight,
			thunderWeight,
			finalWeather,
			suppressed,
			remainingThunderCooldownSegments,
			duration
		);
		lastSnapshot = snapshot;
		return snapshot;
	}

	private static void applyWeatherToData(WeatherData weatherData, WeatherOutcome.FinalWeather weather, int durationTicks) {
		weatherData.setClearWeatherTime(0);
		weatherData.setRainTime(durationTicks);
		weatherData.setThunderTime(durationTicks);
		switch (weather) {
			case CLEAR -> {
				weatherData.setRaining(false);
				weatherData.setThundering(false);
			}
			case RAIN -> {
				weatherData.setRaining(true);
				weatherData.setThundering(false);
			}
			case THUNDER -> {
				weatherData.setRaining(true);
				weatherData.setThundering(true);
			}
		}
	}

	private static int sampleSegmentDuration(RandomSource random, CycleWeatherConfig cfg) {
		int min = Math.max(20, cfg.weatherSegmentMinTicks);
		int max = Math.max(min, cfg.weatherSegmentMaxTicks);
		if (min == max) {
			return min;
		}
		return min + random.nextInt(max - min + 1);
	}
}
