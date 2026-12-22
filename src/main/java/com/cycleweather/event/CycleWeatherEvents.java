package com.cycleweather.event;

import com.cycleweather.core.DayCycleController;
import com.cycleweather.core.WeatherLotteryController;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

/**
 * Registers Logical Server lifecycle events to isolate per-world runtime state and synchronize initial clock rates.
 */
public final class CycleWeatherEvents {
	private CycleWeatherEvents() {
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			DayCycleController.resetRuntimeState();
			WeatherLotteryController.resetRuntimeState();
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			DayCycleController.syncRateAfterConfigChange(server);
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			DayCycleController.resetRuntimeState();
			WeatherLotteryController.resetRuntimeState();
		});
	}
}
