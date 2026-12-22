package com.cycleweather.mixin;

import com.cycleweather.core.WeatherLotteryController;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Logical-server hook on {@link ServerLevel} weather advancement:
 * - Replaces the vanilla independent rain/thunder timer step with our two-stage weighted weather lottery
 *   while leaving vanilla rainLevel/thunderLevel smoothing and client packet broadcasting completely intact.
 * - Keeps post-sleep {@link ServerLevel#resetWeatherCycle()} clear for a full weather segment.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelWeatherMixin {
	@Redirect(
		method = "advanceWeatherCycle",
		at = @At(value = "INVOKE", target = "Ljava/lang/Boolean;booleanValue()Z")
	)
	private boolean cycleweather$interceptAdvanceWeather(Boolean advanceWeatherRule) {
		if (!Boolean.TRUE.equals(advanceWeatherRule)) {
			return false;
		}
		WeatherLotteryController.advanceWeatherTimers((ServerLevel) (Object) this);
		// Returning false bypasses vanilla's independent rain/thunder countdown block while letting
		// vanilla's smooth rainLevel/thunderLevel interpolation and packet broadcasts run unchanged.
		return false;
	}

	@Inject(method = "resetWeatherCycle", at = @At("TAIL"))
	private void cycleweather$afterResetWeatherCycle(CallbackInfo ci) {
		WeatherLotteryController.onSleepWeatherReset((ServerLevel) (Object) this);
	}
}
