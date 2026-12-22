package com.cycleweather.core;

/**
 * Outcome enums for the two-stage weather lottery.
 */
public final class WeatherOutcome {
	private WeatherOutcome() {
	}

	public enum Stage1Result {
		NONE("None", "weather.cycleweather.none"),
		CLEAR("Clear", "weather.cycleweather.clear"),
		BAD_WEATHER("Bad Weather", "weather.cycleweather.bad");

		private final String label;
		private final String translationKey;

		Stage1Result(String label, String translationKey) {
			this.label = label;
			this.translationKey = translationKey;
		}

		public String label() {
			return this.label;
		}

		public String translationKey() {
			return this.translationKey;
		}
	}

	public enum Stage2Result {
		NOT_APPLICABLE("N/A", "weather.cycleweather.na"),
		RAIN("Rain", "weather.cycleweather.rain"),
		THUNDER("Thunder", "weather.cycleweather.thunder");

		private final String label;
		private final String translationKey;

		Stage2Result(String label, String translationKey) {
			this.label = label;
			this.translationKey = translationKey;
		}

		public String label() {
			return this.label;
		}

		public String translationKey() {
			return this.translationKey;
		}
	}

	public enum FinalWeather {
		CLEAR("Clear", "weather.cycleweather.clear"),
		RAIN("Rain", "weather.cycleweather.rain"),
		THUNDER("Thunder", "weather.cycleweather.thunder");

		private final String label;
		private final String translationKey;

		FinalWeather(String label, String translationKey) {
			this.label = label;
			this.translationKey = translationKey;
		}

		public String label() {
			return this.label;
		}

		public String translationKey() {
			return this.translationKey;
		}
	}
}
