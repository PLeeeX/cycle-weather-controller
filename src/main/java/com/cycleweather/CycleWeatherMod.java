package com.cycleweather;

import com.cycleweather.command.CycleWeatherCommands;
import com.cycleweather.config.CycleWeatherConfigManager;
import com.cycleweather.event.CycleWeatherEvents;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common (main) entrypoint for Cycle & Weather Ratio Controller.
 * Strictly deterministic initialization order:
 * 1. Load & validate JSON config and ensure validated backup
 * 2. Register logical-server lifecycle events
 * 3. Register OP-only Brigadier commands (/cycle, /weatherweight)
 */
public final class CycleWeatherMod implements ModInitializer {
	public static final String MOD_ID = "cycleweather";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// 1. Config, validation, and backup initialization
		CycleWeatherConfigManager.loadOrCreate();

		// 2. Logical-server lifecycle events
		CycleWeatherEvents.register();

		// 3. OP-only Brigadier commands
		CycleWeatherCommands.register();

		LOGGER.info("Cycle & Weather Ratio Controller initialized (common/logical-server side).");
	}
}
