package com.cycleweather.core;

/**
 * Immutable snapshot of the most recent two-stage weather lottery evaluation, displayed by /cycle debug status.
 */
public record WeatherLotterySnapshot(
	boolean hasRolled,
	long rollSequence,
	long gameTimeAtRoll,
	WeatherOutcome.Stage1Result stage1Result,
	double stage1RollValue,
	double stage1ClearThreshold,
	double stage1ClearWeight,
	double stage1BadWeight,
	WeatherOutcome.Stage2Result stage2RawResult,
	double stage2RollValue,
	double stage2RainThreshold,
	double stage2RainWeight,
	double stage2ThunderWeight,
	WeatherOutcome.FinalWeather finalWeather,
	boolean thunderSuppressed,
	int remainingThunderCooldownSegments,
	int assignedDurationTicks
) {
	public static WeatherLotterySnapshot empty() {
		return new WeatherLotterySnapshot(
			false,
			0L,
			0L,
			WeatherOutcome.Stage1Result.NONE,
			Double.NaN,
			Double.NaN,
			8.0D,
			2.0D,
			WeatherOutcome.Stage2Result.NOT_APPLICABLE,
			Double.NaN,
			Double.NaN,
			3.0D,
			1.0D,
			WeatherOutcome.FinalWeather.CLEAR,
			false,
			0,
			0
		);
	}
}
