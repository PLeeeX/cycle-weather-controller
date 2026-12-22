package com.cycleweather.client;

import com.cycleweather.CycleWeatherMod;
import net.fabricmc.api.ClientModInitializer;

/**
 * Isolated client entrypoint (in src/client source set).
 * All cycle ratio, fractional accumulator, weather lottery, and config validation logic runs on the Logical Server.
 */
public final class CycleWeatherClientMod implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		CycleWeatherMod.LOGGER.info("Cycle & Weather Ratio Controller client entrypoint initialized (server-authoritative mode).");
	}
}
