package com.cycleweather.core;

import com.cycleweather.config.ConfigValidator;

/**
 * Pure mathematical engine for total-preserving day/night cycle stepping.
 *
 * Invariants:
 * - Total real duration of one full Overworld day is always 24,000 ticks.
 * - Sunset [12,000, 13,000) and Sunrise [23,000, 24,000) are fixed at 1,000 real ticks each (rate = 1.0).
 * - Day [0, 12,000) and Night [13,000, 23,000) share the remaining 22,000-tick budget strictly by dayWeight:nightWeight:
 *     targetDayRealTicks   = 22,000 * dayWeight / (dayWeight + nightWeight)
 *     targetNightRealTicks = 22,000 * nightWeight / (dayWeight + nightWeight)
 *     dayRate   = 12,000 / targetDayRealTicks
 *     nightRate = 10,000 / targetNightRealTicks
 * - Piecewise-exact stepping across phase boundaries guarantees zero cumulative drift over arbitrary cycles.
 */
public final class CycleRateCalculator {
	private static final double EPSILON = 1.0e-12D;
	private static final int MAX_BOUNDARY_STEPS_PER_TICK = 32;

	private CycleRateCalculator() {
	}

	public record StepResult(
		long newTotalTicks,
		double newAccumulator,
		CyclePhase endPhase,
		double endPhaseRate,
		boolean crossedBoundary
	) {
	}

	public static double targetDayRealTicks(double dayWeight, double nightWeight) {
		double sum = dayWeight + nightWeight;
		return ConfigValidator.ACTIVE_CYCLE_BUDGET_TICKS * (dayWeight / sum);
	}

	public static double targetNightRealTicks(double dayWeight, double nightWeight) {
		double sum = dayWeight + nightWeight;
		return ConfigValidator.ACTIVE_CYCLE_BUDGET_TICKS * (nightWeight / sum);
	}

	public static double dayRate(double dayWeight, double nightWeight) {
		return ConfigValidator.DAY_CLOCK_TICKS / targetDayRealTicks(dayWeight, nightWeight);
	}

	public static double nightRate(double dayWeight, double nightWeight) {
		return ConfigValidator.NIGHT_CLOCK_TICKS / targetNightRealTicks(dayWeight, nightWeight);
	}

	public static double rateForPhase(CyclePhase phase, double dayWeight, double nightWeight) {
		return switch (phase) {
			case DAY -> dayRate(dayWeight, nightWeight);
			case SUNSET -> 1.0D;
			case NIGHT -> nightRate(dayWeight, nightWeight);
			case SUNRISE -> 1.0D;
		};
	}

	public static double sanitizeAccumulator(double value) {
		if (!Double.isFinite(value) || value < 0.0D) {
			return 0.0D;
		}
		if (value >= 1.0D) {
			return value - Math.floor(value);
		}
		return value;
	}

	/**
	 * Advances the Overworld clock by exactly 1.0 real server tick using double-precision fractional accumulation
	 * and exact piecewise phase boundary transitions.
	 */
	public static StepResult advanceOneRealTick(
		long startTotalTicks,
		double startAccumulator,
		double dayWeight,
		double nightWeight
	) {
		long ticks = Math.max(0L, startTotalTicks);
		double acc = sanitizeAccumulator(startAccumulator);
		double remainingRealTick = 1.0D;
		boolean crossed = false;

		for (int iter = 0; iter < MAX_BOUNDARY_STEPS_PER_TICK && remainingRealTick > EPSILON; iter++) {
			long timeOfDay = Math.floorMod(ticks, CyclePhase.FULL_DAY_TICKS);
			CyclePhase phase = CyclePhase.fromTimeOfDay(timeOfDay);
			double rate = rateForPhase(phase, dayWeight, nightWeight);

			long clockTicksToBoundary = phase.endTickExclusive() - timeOfDay;
			double neededClock = Math.max(0.0D, clockTicksToBoundary - acc);
			double realToBoundary = neededClock / rate;

			if (remainingRealTick < realToBoundary - EPSILON) {
				acc += remainingRealTick * rate;
				long whole = (long) Math.floor(acc);
				acc -= whole;
				if (acc < 0.0D || acc < EPSILON) {
					acc = 0.0D;
				} else if (acc >= 1.0D - EPSILON) {
					whole += 1L;
					acc = 0.0D;
				}
				ticks += whole;
				remainingRealTick = 0.0D;
				break;
			}

			// Exact boundary hit/crossing: land cleanly on phase start and continue remaining real-tick fraction
			ticks += clockTicksToBoundary;
			acc = 0.0D;
			remainingRealTick -= realToBoundary;
			crossed = true;
		}

		CyclePhase endPhase = CyclePhase.fromTimeOfDay(ticks);
		double endRate = rateForPhase(endPhase, dayWeight, nightWeight);
		return new StepResult(ticks, sanitizeAccumulator(acc), endPhase, endRate, crossed);
	}
}
