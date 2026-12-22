package com.cycleweather.core;

import com.cycleweather.config.CycleWeatherConfig;
import com.cycleweather.config.CycleWeatherConfigManager;
import com.cycleweather.mixin.ServerClockInstanceAccessor;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.Optional;

/**
 * Logical-server controller for the Overworld day/night cycle clock.
 * Preserves the fractional tick accumulator across ratio updates and config reloads.
 */
public final class DayCycleController {
	private static double fractionalAccumulator = 0.0D;
	private static boolean initialized = false;
	private static long lastKnownTotalTicks = 0L;
	private static float lastSyncedRate = Float.NaN;
	private static CyclePhase lastKnownPhase = CyclePhase.DAY;

	private DayCycleController() {
	}

	public record CycleStatusSnapshot(
		long totalTicks,
		long timeOfDay,
		CyclePhase currentPhase,
		double fractionalAccumulator,
		double currentPhaseRate,
		double dayRate,
		double nightRate,
		double targetDayRealTicks,
		double targetNightRealTicks,
		boolean clockPaused,
		boolean advanceTimeEnabled
	) {
	}

	/**
	 * Resets transient runtime state on server start/stop so switching worlds never leaks state.
	 */
	public static synchronized void resetRuntimeState() {
		fractionalAccumulator = 0.0D;
		initialized = false;
		lastKnownTotalTicks = 0L;
		lastSyncedRate = Float.NaN;
		lastKnownPhase = CyclePhase.DAY;
	}

	public static synchronized double getFractionalAccumulator() {
		return fractionalAccumulator;
	}

	public static synchronized CyclePhase getLastKnownPhase() {
		return lastKnownPhase;
	}

	/**
	 * Advances the Overworld clock by one logical server tick.
	 * Called from {@link com.cycleweather.mixin.ServerClockManagerMixin} when GameRules.ADVANCE_TIME is true.
	 */
	public static synchronized void tickOverworldClock(
		MinecraftServer server,
		ServerClockManager clockManager,
		Holder<WorldClock> clockHolder,
		ServerClockManager.ServerClockInstance instance
	) {
		if (server == null || clockManager == null || clockHolder == null || instance == null) {
			return;
		}
		ServerClockInstanceAccessor accessor = (ServerClockInstanceAccessor) instance;
		if (accessor.cycleweather$isPaused()) {
			return;
		}

		long currentTotalTicks = accessor.cycleweather$getTotalTicks();
		float instancePartial = accessor.cycleweather$getPartialTick();

		if (!initialized) {
			fractionalAccumulator = CycleRateCalculator.sanitizeAccumulator(instancePartial);
			lastKnownTotalTicks = currentTotalTicks;
			lastKnownPhase = CyclePhase.fromTimeOfDay(currentTotalTicks);
			initialized = true;
		} else if (currentTotalTicks != lastKnownTotalTicks) {
			// Clock was moved externally (e.g. player sleep wake-up, /time set, or /time add).
			// Vanilla setTotalTicks / moveToTimeMarker zeroes partialTick; /time add preserves it.
			if (instancePartial == 0.0F) {
				fractionalAccumulator = 0.0D;
			}
			lastKnownTotalTicks = currentTotalTicks;
		}

		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		CycleRateCalculator.StepResult step = CycleRateCalculator.advanceOneRealTick(
			currentTotalTicks,
			fractionalAccumulator,
			cfg.dayWeight,
			cfg.nightWeight
		);

		fractionalAccumulator = step.newAccumulator();
		lastKnownTotalTicks = step.newTotalTicks();
		lastKnownPhase = step.endPhase();

		accessor.cycleweather$setTotalTicks(step.newTotalTicks());
		accessor.cycleweather$setPartialTick((float) step.newAccumulator());

		float targetRate = (float) step.endPhaseRate();
		if (Float.isFinite(targetRate) && targetRate > 0.0F) {
			boolean rateChanged = !Float.isFinite(lastSyncedRate)
				|| Math.abs(targetRate - lastSyncedRate) > 1.0e-6F
				|| Math.abs(accessor.cycleweather$getRate() - targetRate) > 1.0e-6F;
			if (rateChanged) {
				lastSyncedRate = targetRate;
				// Sync rate + current totalTicks + preserved partialTick to all clients & invalidate tick cache
				clockManager.setRate(clockHolder, targetRate);
			}
		}
	}

	/**
	 * Immediately applies the active config's phase rate to the Overworld clock without resetting the fractional accumulator.
	 * Called after /cycle ratio or /cycle config reload succeeds.
	 */
	public static synchronized void syncRateAfterConfigChange(MinecraftServer server) {
		if (server == null) {
			return;
		}
		Optional<Holder.Reference<WorldClock>> overworldOpt = resolveOverworldClock(server);
		if (overworldOpt.isEmpty()) {
			return;
		}
		Holder<WorldClock> clockHolder = overworldOpt.get();
		ServerClockManager clockManager = server.clockManager();
		ServerClockManager.ServerClockInstance instance = clockManager.getInstance(clockHolder);
		ServerClockInstanceAccessor accessor = (ServerClockInstanceAccessor) instance;

		long totalTicks = accessor.cycleweather$getTotalTicks();
		if (!initialized) {
			fractionalAccumulator = CycleRateCalculator.sanitizeAccumulator(accessor.cycleweather$getPartialTick());
			lastKnownTotalTicks = totalTicks;
			initialized = true;
		}

		CyclePhase phase = CyclePhase.fromTimeOfDay(totalTicks);
		lastKnownPhase = phase;
		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		float newRate = (float) CycleRateCalculator.rateForPhase(phase, cfg.dayWeight, cfg.nightWeight);

		if (Float.isFinite(newRate) && newRate > 0.0F) {
			// Explicitly preserve fractionalAccumulator and instance partialTick!
			accessor.cycleweather$setPartialTick((float) fractionalAccumulator);
			lastSyncedRate = newRate;
			clockManager.setRate(clockHolder, newRate);
		}
	}

	/**
	 * Captures a full diagnostic snapshot for /cycle debug status.
	 */
	public static synchronized CycleStatusSnapshot captureStatus(MinecraftServer server) {
		CycleWeatherConfig cfg = CycleWeatherConfigManager.get();
		double dayRate = CycleRateCalculator.dayRate(cfg.dayWeight, cfg.nightWeight);
		double nightRate = CycleRateCalculator.nightRate(cfg.dayWeight, cfg.nightWeight);
		double targetDay = CycleRateCalculator.targetDayRealTicks(cfg.dayWeight, cfg.nightWeight);
		double targetNight = CycleRateCalculator.targetNightRealTicks(cfg.dayWeight, cfg.nightWeight);

		long totalTicks = lastKnownTotalTicks;
		boolean paused = false;
		boolean advanceTime = true;

		if (server != null) {
			var overworld = server.overworld();
			advanceTime = overworld == null
				|| Boolean.TRUE.equals(overworld.getGameRules().get(GameRules.ADVANCE_TIME));
			Optional<Holder.Reference<WorldClock>> overworldOpt = resolveOverworldClock(server);
			if (overworldOpt.isPresent()) {
				ServerClockManager.ServerClockInstance instance = server.clockManager().getInstance(overworldOpt.get());
				totalTicks = instance.totalTicks();
				paused = instance.isPaused();
				if (!initialized) {
					fractionalAccumulator = CycleRateCalculator.sanitizeAccumulator(instance.partialTick());
					lastKnownTotalTicks = totalTicks;
					initialized = true;
				}
			}
		}

		long timeOfDay = Math.floorMod(totalTicks, CyclePhase.FULL_DAY_TICKS);
		CyclePhase phase = CyclePhase.fromTimeOfDay(timeOfDay);
		double currentRate = CycleRateCalculator.rateForPhase(phase, cfg.dayWeight, cfg.nightWeight);

		return new CycleStatusSnapshot(
			totalTicks,
			timeOfDay,
			phase,
			fractionalAccumulator,
			currentRate,
			dayRate,
			nightRate,
			targetDay,
			targetNight,
			paused,
			advanceTime
		);
	}

	private static Optional<Holder.Reference<WorldClock>> resolveOverworldClock(MinecraftServer server) {
		return server.registryAccess()
			.lookup(Registries.WORLD_CLOCK)
			.flatMap(registry -> registry.get(WorldClocks.OVERWORLD));
	}
}
