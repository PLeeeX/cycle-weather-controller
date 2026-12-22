package com.cycleweather.config;

/**
 * Result of a config load, reload, or command-driven update operation.
 */
public record ConfigOperationResult(boolean success, String message, CycleWeatherConfig activeConfig) {
	public static ConfigOperationResult ok(String message, CycleWeatherConfig activeConfig) {
		return new ConfigOperationResult(true, message, activeConfig);
	}

	public static ConfigOperationResult rejected(String reason, CycleWeatherConfig preservedConfig) {
		return new ConfigOperationResult(false, reason, preservedConfig);
	}
}
