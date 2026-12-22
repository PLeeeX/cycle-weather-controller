package com.cycleweather;

import com.cycleweather.config.ConfigValidator;
import com.cycleweather.config.CycleWeatherConfig;
import com.cycleweather.config.CycleWeatherConfigManager;
import net.fabricmc.api.DedicatedServerModInitializer;

/**
 * Dedicated server entrypoint (contains zero client references).
 */
public final class CycleWeatherServerMod implements DedicatedServerModInitializer {
	@Override
	public void onInitializeServer() {
		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		CycleWeatherMod.LOGGER.info(
			"Cycle & Weather Ratio Controller dedicated server ready (cycle={}:{}, weather={}:{}, storm={}:{}, thunderCooldown={}).",
			ConfigValidator.formatNumber(cfg.dayWeight),
			ConfigValidator.formatNumber(cfg.nightWeight),
			ConfigValidator.formatNumber(cfg.clearWeight),
			ConfigValidator.formatNumber(cfg.badWeatherWeight),
			ConfigValidator.formatNumber(cfg.rainWeight),
			ConfigValidator.formatNumber(cfg.thunderWeight),
			cfg.thunderCooldownEnabled
		);
	}
}
