package com.cycleweather.mixin;

import com.cycleweather.core.DayCycleController;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Logical-server hook on {@link ServerClockManager#tick()} to drive the Overworld clock with
 * total-preserving day/night ratio rates (keeping Sunset 12,000-13,000 and Sunrise 23,000-24,000 fixed).
 * All other world clocks (such as THE_END or third-party clocks) continue ticking with vanilla behavior.
 */
@Mixin(ServerClockManager.class)
public abstract class ServerClockManagerMixin {
	@Shadow
	private MinecraftServer server;

	@Shadow
	@Final
	private Map<Holder<WorldClock>, ServerClockManager.ServerClockInstance> clocks;

	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void cycleweather$onClockManagerTick(CallbackInfo ci) {
		if (this.server == null || this.clocks == null) {
			return;
		}

		var overworld = this.server.overworld();
		if (overworld == null) {
			return;
		}
		boolean advanceTime = Boolean.TRUE.equals(
			overworld.getGameRules().get(GameRules.ADVANCE_TIME)
		);
		if (!advanceTime) {
			return;
		}

		ServerClockManager self = (ServerClockManager) (Object) this;
		for (Map.Entry<Holder<WorldClock>, ServerClockManager.ServerClockInstance> entry : this.clocks.entrySet()) {
			Holder<WorldClock> clockHolder = entry.getKey();
			ServerClockManager.ServerClockInstance instance = entry.getValue();
			if (clockHolder == null || instance == null) {
				continue;
			}
			if (clockHolder.is(WorldClocks.OVERWORLD)) {
				DayCycleController.tickOverworldClock(this.server, self, clockHolder, instance);
			} else {
				instance.tick();
			}
		}

		self.setDirty();
		ci.cancel();
	}
}
