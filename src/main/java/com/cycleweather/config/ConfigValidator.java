package com.cycleweather.config;

import java.util.Locale;

/**
 * Strict validator for all ratio weights, cooldown parameters, and weather duration bounds.
 * Rejects 0, negative numbers, NaN, Infinity, null, and degenerate ratios that would collapse a phase below 1 tick.
 */
public final class ConfigValidator {
	public static final int DAY_CLOCK_TICKS = 12_000;
	public static final int SUNSET_CLOCK_TICKS = 1_000;
	public static final int NIGHT_CLOCK_TICKS = 10_000;
	public static final int SUNRISE_CLOCK_TICKS = 1_000;
	public static final int ACTIVE_CYCLE_BUDGET_TICKS = DAY_CLOCK_TICKS + NIGHT_CLOCK_TICKS; // 22,000

	public static final int MIN_COOLDOWN_SEGMENTS = 1;
	public static final int MAX_COOLDOWN_SEGMENTS = 1_000;
	public static final int MIN_WEATHER_SEGMENT_TICKS = 20;
	public static final int MAX_WEATHER_SEGMENT_TICKS = 720_000;

	private ConfigValidator() {
	}

	public record ValidationResult(boolean valid, String reason) {
		public static ValidationResult ok() {
			return new ValidationResult(true, "OK");
		}

		public static ValidationResult error(String reason) {
			return new ValidationResult(false, reason == null || reason.isBlank() ? "Invalid configuration value" : reason);
		}
	}

	public record ParsedNumber(boolean valid, double value, String reason) {
		public static ParsedNumber ok(double value) {
			return new ParsedNumber(true, value, "OK");
		}

		public static ParsedNumber error(String reason) {
			return new ParsedNumber(false, Double.NaN, reason);
		}
	}

	public static ParsedNumber parseFinitePositiveDouble(String raw, String fieldName) {
		if (raw == null || raw.isBlank()) {
			return ParsedNumber.error(fieldName + " must not be empty");
		}
		String trimmed = raw.trim();
		double parsed;
		try {
			parsed = Double.parseDouble(trimmed);
		} catch (NumberFormatException ex) {
			return ParsedNumber.error(fieldName + " is not a valid number: '" + trimmed + "'");
		}
		if (!Double.isFinite(parsed)) {
			return ParsedNumber.error(fieldName + " must be finite (rejected NaN/Infinity): '" + trimmed + "'");
		}
		if (parsed <= 0.0D) {
			return ParsedNumber.error(fieldName + " must be > 0 (got " + formatNumber(parsed) + ")");
		}
		return ParsedNumber.ok(parsed);
	}

	public static ValidationResult validateCycleWeights(double dayWeight, double nightWeight) {
		ValidationResult dayCheck = validatePositiveFinite(dayWeight, "dayWeight");
		if (!dayCheck.valid()) {
			return dayCheck;
		}
		ValidationResult nightCheck = validatePositiveFinite(nightWeight, "nightWeight");
		if (!nightCheck.valid()) {
			return nightCheck;
		}
		double sum = dayWeight + nightWeight;
		if (!Double.isFinite(sum) || sum <= 0.0D) {
			return ValidationResult.error("dayWeight + nightWeight overflowed or is non-positive");
		}
		double targetDayRealTicks = ACTIVE_CYCLE_BUDGET_TICKS * (dayWeight / sum);
		double targetNightRealTicks = ACTIVE_CYCLE_BUDGET_TICKS * (nightWeight / sum);
		if (!Double.isFinite(targetDayRealTicks) || targetDayRealTicks < 1.0D) {
			return ValidationResult.error("dayWeight/nightWeight ratio collapses Day below 1 tick");
		}
		if (!Double.isFinite(targetNightRealTicks) || targetNightRealTicks < 1.0D) {
			return ValidationResult.error("dayWeight/nightWeight ratio collapses Night below 1 tick");
		}
		double dayRate = DAY_CLOCK_TICKS / targetDayRealTicks;
		double nightRate = NIGHT_CLOCK_TICKS / targetNightRealTicks;
		float dayRateF = (float) dayRate;
		float nightRateF = (float) nightRate;
		if (!Double.isFinite(dayRate) || dayRate <= 0.0D || !Float.isFinite(dayRateF) || dayRateF <= 0.0F) {
			return ValidationResult.error("Computed Day progression rate is invalid");
		}
		if (!Double.isFinite(nightRate) || nightRate <= 0.0D || !Float.isFinite(nightRateF) || nightRateF <= 0.0F) {
			return ValidationResult.error("Computed Night progression rate is invalid");
		}
		return ValidationResult.ok();
	}

	public static ValidationResult validateWeatherStage1Weights(double clearWeight, double badWeatherWeight) {
		ValidationResult clearCheck = validatePositiveFinite(clearWeight, "clearWeight");
		if (!clearCheck.valid()) {
			return clearCheck;
		}
		ValidationResult badCheck = validatePositiveFinite(badWeatherWeight, "badWeatherWeight");
		if (!badCheck.valid()) {
			return badCheck;
		}
		double sum = clearWeight + badWeatherWeight;
		if (!Double.isFinite(sum) || sum <= 0.0D) {
			return ValidationResult.error("clearWeight + badWeatherWeight overflowed or is non-positive");
		}
		return ValidationResult.ok();
	}

	public static ValidationResult validateWeatherStage2Weights(double rainWeight, double thunderWeight) {
		ValidationResult rainCheck = validatePositiveFinite(rainWeight, "rainWeight");
		if (!rainCheck.valid()) {
			return rainCheck;
		}
		ValidationResult thunderCheck = validatePositiveFinite(thunderWeight, "thunderWeight");
		if (!thunderCheck.valid()) {
			return thunderCheck;
		}
		double sum = rainWeight + thunderWeight;
		if (!Double.isFinite(sum) || sum <= 0.0D) {
			return ValidationResult.error("rainWeight + thunderWeight overflowed or is non-positive");
		}
		return ValidationResult.ok();
	}

	public static ValidationResult validateThunderCooldownSegments(int segments) {
		if (segments < MIN_COOLDOWN_SEGMENTS || segments > MAX_COOLDOWN_SEGMENTS) {
			return ValidationResult.error(
				"thunderCooldownSegments must be between " + MIN_COOLDOWN_SEGMENTS + " and " + MAX_COOLDOWN_SEGMENTS
					+ " (got " + segments + ")"
			);
		}
		return ValidationResult.ok();
	}

	public static ValidationResult validateWeatherSegmentRange(int minTicks, int maxTicks) {
		if (minTicks < MIN_WEATHER_SEGMENT_TICKS || minTicks > MAX_WEATHER_SEGMENT_TICKS) {
			return ValidationResult.error(
				"weatherSegmentMinTicks must be between " + MIN_WEATHER_SEGMENT_TICKS + " and " + MAX_WEATHER_SEGMENT_TICKS
					+ " (got " + minTicks + ")"
			);
		}
		if (maxTicks < minTicks || maxTicks > MAX_WEATHER_SEGMENT_TICKS) {
			return ValidationResult.error(
				"weatherSegmentMaxTicks must be >= weatherSegmentMinTicks (" + minTicks + ") and <= " + MAX_WEATHER_SEGMENT_TICKS
					+ " (got " + maxTicks + ")"
			);
		}
		return ValidationResult.ok();
	}

	public static ValidationResult validateAll(CycleWeatherConfig config) {
		if (config == null) {
			return ValidationResult.error("Configuration object is null");
		}
		ValidationResult cycle = validateCycleWeights(config.dayWeight, config.nightWeight);
		if (!cycle.valid()) {
			return cycle;
		}
		ValidationResult stage1 = validateWeatherStage1Weights(config.clearWeight, config.badWeatherWeight);
		if (!stage1.valid()) {
			return stage1;
		}
		ValidationResult stage2 = validateWeatherStage2Weights(config.rainWeight, config.thunderWeight);
		if (!stage2.valid()) {
			return stage2;
		}
		ValidationResult cooldown = validateThunderCooldownSegments(config.thunderCooldownSegments);
		if (!cooldown.valid()) {
			return cooldown;
		}
		return validateWeatherSegmentRange(config.weatherSegmentMinTicks, config.weatherSegmentMaxTicks);
	}

	private static ValidationResult validatePositiveFinite(double value, String fieldName) {
		if (!Double.isFinite(value)) {
			return ValidationResult.error(fieldName + " must be finite (rejected NaN/Infinity)");
		}
		if (value <= 0.0D) {
			return ValidationResult.error(fieldName + " must be > 0 (got " + formatNumber(value) + ")");
		}
		return ValidationResult.ok();
	}

	public static String formatNumber(double value) {
		if (!Double.isFinite(value)) {
			return Double.toString(value);
		}
		if (Math.rint(value) == value && Math.abs(value) < 1_000_000.0D) {
			return Long.toString((long) value);
		}
		return String.format(Locale.ROOT, "%.4f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
	}
}
