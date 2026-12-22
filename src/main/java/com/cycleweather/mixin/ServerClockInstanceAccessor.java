package com.cycleweather.mixin;

import net.minecraft.world.clock.ServerClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Compile-time checked accessor for Minecraft 26+ {@link ServerClockManager.ServerClockInstance} fields.
 */
@Mixin(ServerClockManager.ServerClockInstance.class)
public interface ServerClockInstanceAccessor {
	@Accessor("totalTicks")
	long cycleweather$getTotalTicks();

	@Accessor("totalTicks")
	void cycleweather$setTotalTicks(long totalTicks);

	@Accessor("partialTick")
	float cycleweather$getPartialTick();

	@Accessor("partialTick")
	void cycleweather$setPartialTick(float partialTick);

	@Accessor("rate")
	float cycleweather$getRate();

	@Accessor("rate")
	void cycleweather$setRate(float rate);

	@Accessor("paused")
	boolean cycleweather$isPaused();
}
