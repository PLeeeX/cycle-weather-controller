package com.cycleweather.core;

/**
 * The four phases of the vanilla 24,000-tick Overworld day cycle.
 * Sunset (12,000..13,000) and Sunrise (23,000..24,000) remain fixed at 1,000 real ticks each.
 */
public enum CyclePhase {
	DAY(0, 12_000, "Day", "phase.cycleweather.day", false),
	SUNSET(12_000, 13_000, "Sunset", "phase.cycleweather.sunset", true),
	NIGHT(13_000, 23_000, "Night", "phase.cycleweather.night", false),
	SUNRISE(23_000, 24_000, "Sunrise", "phase.cycleweather.sunrise", true);

	public static final long FULL_DAY_TICKS = 24_000L;

	private final int startTickInclusive;
	private final int endTickExclusive;
	private final String displayName;
	private final String translationKey;
	private final boolean fixedDuration;

	CyclePhase(int startTickInclusive, int endTickExclusive, String displayName, String translationKey, boolean fixedDuration) {
		this.startTickInclusive = startTickInclusive;
		this.endTickExclusive = endTickExclusive;
		this.displayName = displayName;
		this.translationKey = translationKey;
		this.fixedDuration = fixedDuration;
	}

	public int startTickInclusive() {
		return this.startTickInclusive;
	}

	public int endTickExclusive() {
		return this.endTickExclusive;
	}

	public int clockSpanTicks() {
		return this.endTickExclusive - this.startTickInclusive;
	}

	public String displayName() {
		return this.displayName;
	}

	public String translationKey() {
		return this.translationKey;
	}

	public boolean isFixedDuration() {
		return this.fixedDuration;
	}

	public static CyclePhase fromTimeOfDay(long totalOrTimeOfDay) {
		long timeOfDay = Math.floorMod(totalOrTimeOfDay, FULL_DAY_TICKS);
		if (timeOfDay < 12_000L) {
			return DAY;
		}
		if (timeOfDay < 13_000L) {
			return SUNSET;
		}
		if (timeOfDay < 23_000L) {
			return NIGHT;
		}
		return SUNRISE;
	}
}
