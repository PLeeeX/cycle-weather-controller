package com.cycleweather.config;

/**
 * Immutable-by-convention configuration snapshot for Cycle & Weather Ratio Controller.
 * Stored as JSON at config/cycleweather.json with a validated backup at config/cycleweather.json.bak.
 */
public final class CycleWeatherConfig {
	// Day/Night cycle ratio weights (total day remains 24,000 ticks; sunset/sunrise fixed at 1,000 each; day+night budget = 22,000)
	public double dayWeight = 1.0D;
	public double nightWeight = 1.0D;

	// Weather Stage 1: Clear vs Bad Weather lottery weights (default 8:2)
	public double clearWeight = 8.0D;
	public double badWeatherWeight = 2.0D;

	// Weather Stage 2 (when Bad Weather wins): Rain vs Thunder lottery weights (default 3:1)
	public double rainWeight = 3.0D;
	public double thunderWeight = 1.0D;

	// Consecutive thunderstorm suppression / cooldown (default OFF)
	public boolean thunderCooldownEnabled = false;
	public int thunderCooldownSegments = 1;

	// Weather segment duration bounds (ticks); equal across weather types so weights match true time share
	public int weatherSegmentMinTicks = 12_000;
	public int weatherSegmentMaxTicks = 24_000;

	public static CycleWeatherConfig createDefault() {
		return new CycleWeatherConfig();
	}

	public CycleWeatherConfig copy() {
		CycleWeatherConfig copy = new CycleWeatherConfig();
		copy.dayWeight = this.dayWeight;
		copy.nightWeight = this.nightWeight;
		copy.clearWeight = this.clearWeight;
		copy.badWeatherWeight = this.badWeatherWeight;
		copy.rainWeight = this.rainWeight;
		copy.thunderWeight = this.thunderWeight;
		copy.thunderCooldownEnabled = this.thunderCooldownEnabled;
		copy.thunderCooldownSegments = this.thunderCooldownSegments;
		copy.weatherSegmentMinTicks = this.weatherSegmentMinTicks;
		copy.weatherSegmentMaxTicks = this.weatherSegmentMaxTicks;
		return copy;
	}
}
