package com.cycleweather.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.cycleweather.CycleWeatherMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Manages JSON persistence, validated backup maintenance, and strict rejection guards for {@link CycleWeatherConfig}.
 *
 * Guarantees:
 * - Invalid inputs (0, negative, NaN/Infinity, null, malformed JSON, degenerate ratios) are rejected cleanly.
 * - On any rejection, both the in-memory active config and the backup file (cycleweather.json.bak) remain intact.
 * - On every valid update, the previous known-good config is preserved in cycleweather.json.bak before atomic replacement.
 */
public final class CycleWeatherConfigManager {
	private static final Gson GSON = new GsonBuilder()
		.setPrettyPrinting()
		.disableHtmlEscaping()
		.create();

	public static final String CONFIG_FILE_NAME = "cycleweather.json";
	public static final String BACKUP_FILE_NAME = "cycleweather.json.bak";

	private static volatile CycleWeatherConfig current = CycleWeatherConfig.createDefault();
	private static volatile Path configDirOverride;
	private static volatile boolean lastValidationPassed = true;
	private static volatile String lastValidationMessage = "Initialized with defaults";
	private static volatile long rejectedOperationCount = 0L;

	private CycleWeatherConfigManager() {
	}

	/**
	 * Diagnostic snapshot for /cycle debug status.
	 */
	public record DiagnosticState(
		boolean lastValidationPassed,
		String lastValidationMessage,
		boolean configFileExists,
		boolean backupFileExists,
		long rejectedOperationCount
	) {
	}

	/**
	 * Overrides the config directory (for isolated automated verification tests only).
	 */
	public static synchronized void setConfigDirForTesting(Path dir) {
		configDirOverride = dir;
		current = CycleWeatherConfig.createDefault();
		lastValidationPassed = true;
		lastValidationMessage = "Reset for testing";
		rejectedOperationCount = 0L;
	}

	public static Path getConfigDir() {
		Path override = configDirOverride;
		if (override != null) {
			return override;
		}
		return FabricLoader.getInstance().getConfigDir();
	}

	public static Path getConfigPath() {
		return getConfigDir().resolve(CONFIG_FILE_NAME);
	}

	public static Path getBackupPath() {
		return getConfigDir().resolve(BACKUP_FILE_NAME);
	}

	public static CycleWeatherConfig get() {
		CycleWeatherConfig cfg = current;
		return cfg != null ? cfg : CycleWeatherConfig.createDefault();
	}

	public static DiagnosticState getDiagnosticState() {
		return new DiagnosticState(
			lastValidationPassed,
			lastValidationMessage,
			Files.exists(getConfigPath()),
			Files.exists(getBackupPath()),
			rejectedOperationCount
		);
	}

	/**
	 * Loads cycleweather.json on mod startup, creating defaults + initial backup if absent.
	 * If cycleweather.json is invalid, preserves cycleweather.json.bak and falls back to the backup (if valid) or defaults.
	 */
	public static synchronized ConfigOperationResult loadOrCreate() {
		Path configPath = getConfigPath();
		Path backupPath = getBackupPath();

		if (!Files.exists(configPath)) {
			CycleWeatherConfig defaults = CycleWeatherConfig.createDefault();
			current = defaults;
			boolean savedMain = writeJsonAtomic(configPath, defaults);
			boolean savedBackup = writeJsonAtomic(backupPath, defaults);
			lastValidationPassed = true;
			lastValidationMessage = (savedMain && savedBackup)
				? "Created default config and initial backup"
				: "Initialized default config (disk write warning)";
			CycleWeatherMod.LOGGER.info("Created default Cycle & Weather config at {}", configPath);
			return ConfigOperationResult.ok(lastValidationMessage, current);
		}

		ParseOutcome parsed = readAndValidateFile(configPath);
		if (parsed.valid()) {
			current = parsed.config();
			// Ensure backup exists and holds a valid baseline
			if (!Files.exists(backupPath)) {
				writeJsonAtomic(backupPath, current);
			}
			lastValidationPassed = true;
			lastValidationMessage = "Loaded valid config from disk";
			CycleWeatherMod.LOGGER.info("Loaded Cycle & Weather config from {}", configPath);
			return ConfigOperationResult.ok(lastValidationMessage, current);
		}

		// Invalid primary config on startup: NEVER overwrite backup!
		rejectedOperationCount++;
		lastValidationPassed = false;
		lastValidationMessage = "Startup config rejected: " + parsed.error();
		CycleWeatherMod.LOGGER.error(
			"Invalid config in {} ({}). Preserving backup at {} and attempting backup fallback.",
			configPath,
			parsed.error(),
			backupPath
		);

		if (Files.exists(backupPath)) {
			ParseOutcome backupParsed = readAndValidateFile(backupPath);
			if (backupParsed.valid()) {
				current = backupParsed.config();
				lastValidationMessage = "Startup config rejected (" + parsed.error() + "); loaded valid backup";
				CycleWeatherMod.LOGGER.warn("Restored active in-memory config from valid backup {}", backupPath);
				return ConfigOperationResult.rejected(lastValidationMessage, current);
			}
		}

		if (current == null || !ConfigValidator.validateAll(current).valid()) {
			current = CycleWeatherConfig.createDefault();
		}
		return ConfigOperationResult.rejected(lastValidationMessage, current);
	}

	/**
	 * Reloads cycleweather.json from disk.
	 * On validation or parse error, keeps the previous valid in-memory config AND keeps cycleweather.json.bak untouched.
	 */
	public static synchronized ConfigOperationResult reload() {
		Path configPath = getConfigPath();
		Path backupPath = getBackupPath();

		if (!Files.exists(configPath)) {
			rejectedOperationCount++;
			lastValidationPassed = false;
			lastValidationMessage = "Reload rejected: config file does not exist (" + configPath + ")";
			CycleWeatherMod.LOGGER.warn("{}", lastValidationMessage);
			return ConfigOperationResult.rejected(lastValidationMessage, get());
		}

		ParseOutcome parsed = readAndValidateFile(configPath);
		if (!parsed.valid()) {
			rejectedOperationCount++;
			lastValidationPassed = false;
			lastValidationMessage = "Reload rejected: " + parsed.error();
			CycleWeatherMod.LOGGER.warn(
				"Rejected invalid config reload from {} ({}). Active config and backup preserved.",
				configPath,
				parsed.error()
			);
			return ConfigOperationResult.rejected(parsed.error(), get());
		}

		CycleWeatherConfig previousValid = get().copy();
		// Save previous valid state as backup before switching to the newly loaded valid config
		writeJsonAtomic(backupPath, previousValid);
		current = parsed.config();
		lastValidationPassed = true;
		lastValidationMessage = "Reloaded valid config from disk";
		CycleWeatherMod.LOGGER.info("Reloaded Cycle & Weather config from {}", configPath);
		return ConfigOperationResult.ok(lastValidationMessage, current);
	}

	/**
	 * Validates and persists a new day/night ratio.
	 * Does NOT touch the fractional tick accumulator (handled by caller/DayCycleController).
	 */
	public static synchronized ConfigOperationResult updateCycleRatio(double dayWeight, double nightWeight) {
		ConfigValidator.ValidationResult check = ConfigValidator.validateCycleWeights(dayWeight, nightWeight);
		if (!check.valid()) {
			return recordRejection("Cycle ratio rejected: " + check.reason());
		}

		CycleWeatherConfig candidate = get().copy();
		candidate.dayWeight = dayWeight;
		candidate.nightWeight = nightWeight;
		return commitValidatedUpdate(candidate, "Updated day/night ratio to "
			+ ConfigValidator.formatNumber(dayWeight) + ":" + ConfigValidator.formatNumber(nightWeight));
	}

	/**
	 * Validates and persists Stage 1 weather ratio (Clear vs Bad Weather).
	 */
	public static synchronized ConfigOperationResult updateWeatherStage1Ratio(double clearWeight, double badWeatherWeight) {
		ConfigValidator.ValidationResult check = ConfigValidator.validateWeatherStage1Weights(clearWeight, badWeatherWeight);
		if (!check.valid()) {
			return recordRejection("Weather Stage 1 ratio rejected: " + check.reason());
		}

		CycleWeatherConfig candidate = get().copy();
		candidate.clearWeight = clearWeight;
		candidate.badWeatherWeight = badWeatherWeight;
		return commitValidatedUpdate(candidate, "Updated weather clear:bad ratio to "
			+ ConfigValidator.formatNumber(clearWeight) + ":" + ConfigValidator.formatNumber(badWeatherWeight));
	}

	/**
	 * Validates and persists Stage 2 weather ratio (Rain vs Thunder).
	 */
	public static synchronized ConfigOperationResult updateWeatherStage2Ratio(double rainWeight, double thunderWeight) {
		ConfigValidator.ValidationResult check = ConfigValidator.validateWeatherStage2Weights(rainWeight, thunderWeight);
		if (!check.valid()) {
			return recordRejection("Weather Stage 2 ratio rejected: " + check.reason());
		}

		CycleWeatherConfig candidate = get().copy();
		candidate.rainWeight = rainWeight;
		candidate.thunderWeight = thunderWeight;
		return commitValidatedUpdate(candidate, "Updated storm rain:thunder ratio to "
			+ ConfigValidator.formatNumber(rainWeight) + ":" + ConfigValidator.formatNumber(thunderWeight));
	}

	/**
	 * Validates and persists thunderstorm cooldown / consecutive suppression settings.
	 */
	public static synchronized ConfigOperationResult updateThunderCooldown(boolean enabled, Integer segmentsOptional) {
		CycleWeatherConfig candidate = get().copy();
		candidate.thunderCooldownEnabled = enabled;
		if (segmentsOptional != null) {
			ConfigValidator.ValidationResult segCheck = ConfigValidator.validateThunderCooldownSegments(segmentsOptional);
			if (!segCheck.valid()) {
				return recordRejection("Thunder cooldown rejected: " + segCheck.reason());
			}
			candidate.thunderCooldownSegments = segmentsOptional;
		}
		return commitValidatedUpdate(
			candidate,
			"Updated thunder cooldown: enabled=" + candidate.thunderCooldownEnabled
				+ ", segments=" + candidate.thunderCooldownSegments
		);
	}

	/**
	 * Records a rejected input (e.g., unparseable string/NaN/Infinity from command) while preserving active config and backup.
	 */
	public static synchronized ConfigOperationResult recordRejection(String reason) {
		rejectedOperationCount++;
		lastValidationPassed = false;
		lastValidationMessage = reason != null ? reason : "Rejected invalid input";
		CycleWeatherMod.LOGGER.warn("{} (previous valid values and backup preserved)", lastValidationMessage);
		return ConfigOperationResult.rejected(lastValidationMessage, get());
	}

	private static ConfigOperationResult commitValidatedUpdate(CycleWeatherConfig candidate, String successMsg) {
		ConfigValidator.ValidationResult fullCheck = ConfigValidator.validateAll(candidate);
		if (!fullCheck.valid()) {
			return recordRejection("Config validation rejected: " + fullCheck.reason());
		}

		Path configPath = getConfigPath();
		Path backupPath = getBackupPath();
		CycleWeatherConfig previousValid = get().copy();

		// 1. Preserve previous valid config in backup file before writing the new config
		boolean backupSaved = writeJsonAtomic(backupPath, previousValid);
		if (!backupSaved) {
			return recordRejection("Failed to write backup file at " + backupPath);
		}

		// 2. Write new validated config atomically
		boolean mainSaved = writeJsonAtomic(configPath, candidate);
		if (!mainSaved) {
			return recordRejection("Failed to write config file at " + configPath);
		}

		// 3. Swap active in-memory config
		current = candidate;
		lastValidationPassed = true;
		lastValidationMessage = successMsg;
		CycleWeatherMod.LOGGER.info("{}", successMsg);
		return ConfigOperationResult.ok(successMsg, current);
	}

	private record ParseOutcome(boolean valid, CycleWeatherConfig config, String error) {
	}

	private static ParseOutcome readAndValidateFile(Path path) {
		JsonElement root;
		try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			root = JsonParser.parseReader(reader);
		} catch (IOException | JsonParseException ex) {
			return new ParseOutcome(false, null, "JSON parse/read error: " + ex.getMessage());
		}

		if (root == null || !root.isJsonObject()) {
			return new ParseOutcome(false, null, "Config root must be a JSON object");
		}

		JsonObject obj = root.getAsJsonObject();
		CycleWeatherConfig parsed = CycleWeatherConfig.createDefault();

		try {
			parsed.dayWeight = readStrictDouble(obj, "dayWeight", parsed.dayWeight);
			parsed.nightWeight = readStrictDouble(obj, "nightWeight", parsed.nightWeight);
			parsed.clearWeight = readStrictDouble(obj, "clearWeight", parsed.clearWeight);
			parsed.badWeatherWeight = readStrictDouble(obj, "badWeatherWeight", parsed.badWeatherWeight);
			parsed.rainWeight = readStrictDouble(obj, "rainWeight", parsed.rainWeight);
			parsed.thunderWeight = readStrictDouble(obj, "thunderWeight", parsed.thunderWeight);
			parsed.thunderCooldownEnabled = readStrictBoolean(obj, "thunderCooldownEnabled", parsed.thunderCooldownEnabled);
			parsed.thunderCooldownSegments = readStrictInt(obj, "thunderCooldownSegments", parsed.thunderCooldownSegments);
			parsed.weatherSegmentMinTicks = readStrictInt(obj, "weatherSegmentMinTicks", parsed.weatherSegmentMinTicks);
			parsed.weatherSegmentMaxTicks = readStrictInt(obj, "weatherSegmentMaxTicks", parsed.weatherSegmentMaxTicks);
		} catch (IllegalArgumentException ex) {
			return new ParseOutcome(false, null, ex.getMessage());
		}

		ConfigValidator.ValidationResult validation = ConfigValidator.validateAll(parsed);
		if (!validation.valid()) {
			return new ParseOutcome(false, null, validation.reason());
		}

		return new ParseOutcome(true, parsed, "OK");
	}

	private static double readStrictDouble(JsonObject obj, String key, double defaultValue) {
		if (!obj.has(key)) {
			return defaultValue;
		}
		JsonElement el = obj.get(key);
		if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
			throw new IllegalArgumentException(key + " must be a finite positive number (got null/non-primitive)");
		}
		JsonPrimitive prim = el.getAsJsonPrimitive();
		if (!prim.isNumber()) {
			throw new IllegalArgumentException(key + " must be a finite positive number (got '" + prim.getAsString() + "')");
		}
		double value;
		try {
			value = prim.getAsDouble();
		} catch (NumberFormatException ex) {
			throw new IllegalArgumentException(key + " is not a valid number");
		}
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException(key + " must be finite (rejected NaN/Infinity)");
		}
		return value;
	}

	private static int readStrictInt(JsonObject obj, String key, int defaultValue) {
		if (!obj.has(key)) {
			return defaultValue;
		}
		JsonElement el = obj.get(key);
		if (el == null || el.isJsonNull() || !el.isJsonPrimitive()) {
			throw new IllegalArgumentException(key + " must be an integer (got null/non-primitive)");
		}
		JsonPrimitive prim = el.getAsJsonPrimitive();
		if (!prim.isNumber()) {
			throw new IllegalArgumentException(key + " must be an integer (got '" + prim.getAsString() + "')");
		}
		double asDouble = prim.getAsDouble();
		if (!Double.isFinite(asDouble) || Math.rint(asDouble) != asDouble || asDouble < Integer.MIN_VALUE || asDouble > Integer.MAX_VALUE) {
			throw new IllegalArgumentException(key + " must be an exact 32-bit integer (got " + asDouble + ")");
		}
		return (int) asDouble;
	}

	private static boolean readStrictBoolean(JsonObject obj, String key, boolean defaultValue) {
		if (!obj.has(key)) {
			return defaultValue;
		}
		JsonElement el = obj.get(key);
		if (el == null || el.isJsonNull() || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
			throw new IllegalArgumentException(key + " must be a boolean (true/false)");
		}
		return el.getAsBoolean();
	}

	private static boolean writeJsonAtomic(Path targetPath, CycleWeatherConfig config) {
		try {
			Path parent = targetPath.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path tempPath = targetPath.resolveSibling(targetPath.getFileName().toString() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(tempPath, StandardCharsets.UTF_8)) {
				GSON.toJson(config, writer);
			}
			try {
				Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicEx) {
				Files.move(tempPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
			}
			return true;
		} catch (IOException ex) {
			CycleWeatherMod.LOGGER.error("Failed to write JSON file {}", targetPath, ex);
			return false;
		}
	}
}
