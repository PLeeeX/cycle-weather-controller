package com.cycleweather;

import com.cycleweather.command.CycleWeatherCommands;
import com.cycleweather.config.ConfigOperationResult;
import com.cycleweather.config.ConfigValidator;
import com.cycleweather.config.CycleWeatherConfig;
import com.cycleweather.config.CycleWeatherConfigManager;
import com.cycleweather.core.CyclePhase;
import com.cycleweather.core.CycleRateCalculator;
import com.cycleweather.core.WeatherLotteryController;
import com.cycleweather.core.WeatherLotterySnapshot;
import com.cycleweather.core.WeatherOutcome;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.suggestions.CustomSuggestion;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.PermissionSet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * Automated verification suite covering:
 * 1. Day/Night ratio total-preservation (24,000 ticks), fixed Sunset (1,000t) & Sunrise (1,000t), zero drift
 * 2. Fractional tick accumulator preservation across mid-day ratio changes
 * 3. Two-stage weather lottery (8:2 Clear:Bad, 3:1 Rain:Thunder) & Thunder cooldown OFF vs ON
 * 4. Strict validation guard (0, negative, NaN, Infinity, degenerate ratio, malformed JSON) & backup preservation
 */
public final class CycleWeatherVerificationSuite {
	private static int passed = 0;

	public static void main(String[] args) throws Exception {
		testCycleTotalPreservation(1.0D, 1.0D, 10);
		testCycleTotalPreservation(3.0D, 1.0D, 10);
		testCycleTotalPreservation(1.0D, 3.0D, 10);
		testCycleTotalPreservation(2.0D, 1.0D, 30);
		testCycleTotalPreservation(6.0D, 5.0D, 10);
		testCycleTotalPreservation(10.0D, 1.0D, 10);
		testPhaseDurationsForThreeToOne();
		testFractionalAccumulatorPreservedOnRatioChange();
		testWeatherTwoStageDistributionAndDefaultCooldownOff();
		testWeatherThunderCooldownSuppression();
		testConfigBackupValidationAndRejectionGuards();
		testCommandRegistrationAndPermissionProviderCheck();

		System.out.println("[CycleWeatherVerificationSuite] ALL " + passed + " CHECKS PASSED.");
	}

	private static void testCommandRegistrationAndPermissionProviderCheck() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		CycleWeatherCommands.registerCommands(dispatcher, null, Commands.CommandSelection.INTEGRATED);

		for (String literal : new String[] { "cycle", "weatherweight" }) {
			CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild(literal);
			assertTrue(root != null, "/" + literal + " root node must be registered");
			assertTrue(
				root.getRequirement() instanceof PermissionProviderCheck<?>,
				"/" + literal + " requirement must be vanilla PermissionProviderCheck for MC 26.4.1+ CommandBox"
			);
			PermissionProviderCheck<?> providerCheck = (PermissionProviderCheck<?>) root.getRequirement();
			assertTrue(!providerCheck.test(() -> PermissionSet.NO_PERMISSIONS), "/" + literal + " must deny non-OP");
			assertTrue(providerCheck.test(() -> PermissionSet.ALL_PERMISSIONS), "/" + literal + " must allow OP");
			assertAllArgumentsSerializable(root);
		}
		passed++;
	}

	private static void assertAllArgumentsSerializable(CommandNode<CommandSourceStack> node) {
		if (node instanceof ArgumentCommandNode<CommandSourceStack, ?> argNode) {
			SerializableArgument.castOrThrow(argNode.getType());
			if (argNode.getCustomSuggestions() != null) {
				CustomSuggestion.castOrThrow(argNode.getCustomSuggestions());
			}
		}
		for (CommandNode<CommandSourceStack> child : node.getChildren()) {
			assertAllArgumentsSerializable(child);
		}
	}

	private static void testCycleTotalPreservation(double dayWeight, double nightWeight, int days) {
		long ticks = 0L;
		double acc = 0.0D;
		int totalRealTicks = days * 24_000;

		for (int i = 0; i < totalRealTicks; i++) {
			CycleRateCalculator.StepResult step = CycleRateCalculator.advanceOneRealTick(ticks, acc, dayWeight, nightWeight);
			ticks = step.newTotalTicks();
			acc = step.newAccumulator();
			assertTrue(acc >= 0.0D && acc < 1.0D, "Accumulator out of [0,1): " + acc);
		}

		long expectedTicks = days * 24_000L;
		assertTrue(
			Math.abs(ticks - expectedTicks) <= 1L,
			"Total ticks drift for " + dayWeight + ":" + nightWeight + " over " + days
				+ " days: expected=" + expectedTicks + ", actual=" + ticks + ", acc=" + acc
		);
		passed++;
	}

	private static void testPhaseDurationsForThreeToOne() {
		long ticks = 0L;
		double acc = 0.0D;
		int dayReal = 0;
		int sunsetReal = 0;
		int nightReal = 0;
		int sunriseReal = 0;

		for (int i = 0; i < 24_000; i++) {
			CyclePhase phaseBefore = CyclePhase.fromTimeOfDay(ticks);
			switch (phaseBefore) {
				case DAY -> dayReal++;
				case SUNSET -> sunsetReal++;
				case NIGHT -> nightReal++;
				case SUNRISE -> sunriseReal++;
			}
			CycleRateCalculator.StepResult step = CycleRateCalculator.advanceOneRealTick(ticks, acc, 3.0D, 1.0D);
			ticks = step.newTotalTicks();
			acc = step.newAccumulator();
		}

		assertEquals(16_500, dayReal, "3:1 Day real ticks");
		assertEquals(1_000, sunsetReal, "3:1 Sunset fixed real ticks");
		assertEquals(5_500, nightReal, "3:1 Night real ticks");
		assertEquals(1_000, sunriseReal, "3:1 Sunrise fixed real ticks");
		assertEquals(24_000L, ticks, "3:1 full cycle total ticks");
		assertTrue(acc < 1e-9D, "3:1 end-of-day residual accumulator should be ~0, got " + acc);
		passed++;
	}

	private static void testFractionalAccumulatorPreservedOnRatioChange() {
		long ticks = 0L;
		double acc = 0.0D;

		// Run 7 ticks at 1:1 (dayRate = 12/11 = 1.090909...) -> accumulator becomes 7/11 = 0.636363...
		for (int i = 0; i < 7; i++) {
			CycleRateCalculator.StepResult step = CycleRateCalculator.advanceOneRealTick(ticks, acc, 1.0D, 1.0D);
			ticks = step.newTotalTicks();
			acc = step.newAccumulator();
		}
		double expectedAccBeforeChange = 7.0D / 11.0D;
		assertApprox(expectedAccBeforeChange, acc, 1e-9D, "Accumulator before ratio switch");

		// Switch ratio to 3:1 WITHOUT resetting accumulator (dayRate = 8/11)
		CycleRateCalculator.StepResult afterSwitch = CycleRateCalculator.advanceOneRealTick(ticks, acc, 3.0D, 1.0D);
		// 7/11 + 8/11 = 15/11 = 1 + 4/11 -> advances 1 tick, new accumulator = 4/11
		assertEquals(ticks + 1L, afterSwitch.newTotalTicks(), "Tick advance after ratio switch with preserved accumulator");
		assertApprox(4.0D / 11.0D, afterSwitch.newAccumulator(), 1e-9D, "Preserved fractional carry after ratio switch");
		passed++;
	}

	private static void testWeatherTwoStageDistributionAndDefaultCooldownOff() {
		WeatherLotteryController.resetRuntimeState();
		CycleWeatherConfig cfg = CycleWeatherConfig.createDefault();
		assertTrue(!cfg.thunderCooldownEnabled, "Default thunderCooldownEnabled must be OFF");

		// Verify consecutive thunderstorms are NOT suppressed when cooldown is OFF (default)
		WeatherLotterySnapshot t1 = WeatherLotteryController.evaluateTwoStageLottery(cfg, 0.95D, 0.95D, 12_000, 100L);
		WeatherLotterySnapshot t2 = WeatherLotteryController.evaluateTwoStageLottery(cfg, 0.95D, 0.95D, 12_000, 200L);
		assertEquals(WeatherOutcome.FinalWeather.THUNDER, t1.finalWeather(), "First thunder roll with cooldown OFF");
		assertEquals(WeatherOutcome.FinalWeather.THUNDER, t2.finalWeather(), "Consecutive thunder roll with cooldown OFF");
		assertTrue(!t1.thunderSuppressed() && !t2.thunderSuppressed(), "No suppression expected when cooldown is OFF");

		// Statistical check over 100,000 rolls at default 8:2 & 3:1
		WeatherLotteryController.resetRuntimeState();
		Random rng = new Random(42L);
		int clearCount = 0;
		int rainCount = 0;
		int thunderCount = 0;
		int total = 100_000;
		for (int i = 0; i < total; i++) {
			WeatherLotterySnapshot s = WeatherLotteryController.evaluateTwoStageLottery(
				cfg, rng.nextDouble(), rng.nextDouble(), 12_000, i
			);
			switch (s.finalWeather()) {
				case CLEAR -> clearCount++;
				case RAIN -> rainCount++;
				case THUNDER -> thunderCount++;
			}
		}
		assertApprox(0.80D, (double) clearCount / total, 0.01D, "Clear share at 8:2");
		assertApprox(0.15D, (double) rainCount / total, 0.01D, "Rain share at 8:2 & 3:1");
		assertApprox(0.05D, (double) thunderCount / total, 0.01D, "Thunder share at 8:2 & 3:1");
		passed++;
	}

	private static void testWeatherThunderCooldownSuppression() {
		WeatherLotteryController.resetRuntimeState();
		CycleWeatherConfig cfg = CycleWeatherConfig.createDefault();
		cfg.thunderCooldownEnabled = true;
		cfg.thunderCooldownSegments = 1;

		WeatherLotterySnapshot r1 = WeatherLotteryController.evaluateTwoStageLottery(cfg, 0.95D, 0.95D, 12_000, 100L);
		assertEquals(WeatherOutcome.FinalWeather.THUNDER, r1.finalWeather(), "Roll 1 thunder allowed");
		assertTrue(!r1.thunderSuppressed(), "Roll 1 not suppressed");
		assertEquals(1, r1.remainingThunderCooldownSegments(), "Roll 1 arms cooldown=1");

		WeatherLotterySnapshot r2 = WeatherLotteryController.evaluateTwoStageLottery(cfg, 0.95D, 0.95D, 12_000, 200L);
		assertEquals(WeatherOutcome.Stage2Result.THUNDER, r2.stage2RawResult(), "Roll 2 raw stage2 was thunder");
		assertEquals(WeatherOutcome.FinalWeather.RAIN, r2.finalWeather(), "Roll 2 downgraded to rain");
		assertTrue(r2.thunderSuppressed(), "Roll 2 marked suppressed");
		assertEquals(0, r2.remainingThunderCooldownSegments(), "Roll 2 decrements cooldown to 0");

		WeatherLotterySnapshot r3 = WeatherLotteryController.evaluateTwoStageLottery(cfg, 0.95D, 0.95D, 12_000, 300L);
		assertEquals(WeatherOutcome.FinalWeather.THUNDER, r3.finalWeather(), "Roll 3 thunder allowed again after cooldown");
		assertTrue(!r3.thunderSuppressed(), "Roll 3 not suppressed");
		passed++;
	}

	private static void testConfigBackupValidationAndRejectionGuards() throws IOException {
		Path tempDir = Files.createTempDirectory("cycleweather-test-");
		try {
			CycleWeatherConfigManager.setConfigDirForTesting(tempDir);

			// 1. Default creation generates config + backup
			ConfigOperationResult init = CycleWeatherConfigManager.loadOrCreate();
			assertTrue(init.success(), "Initial loadOrCreate must succeed");
			assertTrue(Files.exists(CycleWeatherConfigManager.getConfigPath()), "Config file must exist");
			assertTrue(Files.exists(CycleWeatherConfigManager.getBackupPath()), "Backup file must exist");

			// 2. Valid update to 3:1 backs up previous 1:1
			ConfigOperationResult r31 = CycleWeatherConfigManager.updateCycleRatio(3.0D, 1.0D);
			assertTrue(r31.success(), "Valid 3:1 update must succeed");
			assertApprox(3.0D, CycleWeatherConfigManager.get().dayWeight, 1e-9D, "Active dayWeight=3");
			String backupBeforeInvalid = Files.readString(CycleWeatherConfigManager.getBackupPath(), StandardCharsets.UTF_8);
			assertTrue(backupBeforeInvalid.contains("\"dayWeight\": 1.0"), "Backup must hold previous 1.0 dayWeight");

			// 3. Reject 0, negative, NaN, Infinity, degenerate ratio
			double[][] invalidPairs = {
				{0.0D, 1.0D},
				{1.0D, 0.0D},
				{-1.0D, 1.0D},
				{1.0D, -2.5D},
				{Double.NaN, 1.0D},
				{1.0D, Double.POSITIVE_INFINITY},
				{Double.NEGATIVE_INFINITY, 1.0D},
				{1.0e10D, 1.0D}
			};
			for (double[] pair : invalidPairs) {
				ConfigOperationResult bad = CycleWeatherConfigManager.updateCycleRatio(pair[0], pair[1]);
				assertTrue(!bad.success(), "Invalid pair must be rejected: " + pair[0] + ":" + pair[1]);
				assertApprox(3.0D, CycleWeatherConfigManager.get().dayWeight, 1e-9D, "Active dayWeight preserved after rejection");
				assertApprox(1.0D, CycleWeatherConfigManager.get().nightWeight, 1e-9D, "Active nightWeight preserved after rejection");
				String backupAfterInvalid = Files.readString(CycleWeatherConfigManager.getBackupPath(), StandardCharsets.UTF_8);
				assertEquals(backupBeforeInvalid, backupAfterInvalid, "Backup file must remain untouched on invalid input");
			}

			// 4. Reject invalid strings via parseFinitePositiveDouble
			for (String badToken : new String[]{"0", "-3", "NaN", "Infinity", "-Infinity", "abc", ""}) {
				ConfigValidator.ParsedNumber parsed = ConfigValidator.parseFinitePositiveDouble(badToken, "test");
				assertTrue(!parsed.valid(), "Token must be rejected: '" + badToken + "'");
			}

			// 5. Corrupt config file on disk and attempt reload -> rejected, active 3:1 and backup preserved
			Files.writeString(
				CycleWeatherConfigManager.getConfigPath(),
				"{\"dayWeight\": -5, \"nightWeight\": 1}",
				StandardCharsets.UTF_8
			);
			ConfigOperationResult badReload = CycleWeatherConfigManager.reload();
			assertTrue(!badReload.success(), "Reload with negative dayWeight must be rejected");
			assertApprox(3.0D, CycleWeatherConfigManager.get().dayWeight, 1e-9D, "Active config preserved on failed reload");
			String backupAfterReloadFail = Files.readString(CycleWeatherConfigManager.getBackupPath(), StandardCharsets.UTF_8);
			assertEquals(backupBeforeInvalid, backupAfterReloadFail, "Backup preserved on failed reload");

			// 6. Startup recovery when primary JSON is corrupt -> restores valid backup without overwriting it
			CycleWeatherConfigManager.setConfigDirForTesting(tempDir);
			ConfigOperationResult startupRecover = CycleWeatherConfigManager.loadOrCreate();
			assertTrue(!startupRecover.success(), "Startup with corrupt primary JSON reports rejection");
			assertApprox(1.0D, CycleWeatherConfigManager.get().dayWeight, 1e-9D, "Startup falls back to valid backup");
			String backupAfterStartup = Files.readString(CycleWeatherConfigManager.getBackupPath(), StandardCharsets.UTF_8);
			assertEquals(backupBeforeInvalid, backupAfterStartup, "Backup untouched on corrupt startup");

			passed++;
		} finally {
			CycleWeatherConfigManager.setConfigDirForTesting(null);
			Files.deleteIfExists(tempDir.resolve(CycleWeatherConfigManager.CONFIG_FILE_NAME));
			Files.deleteIfExists(tempDir.resolve(CycleWeatherConfigManager.BACKUP_FILE_NAME));
			Files.deleteIfExists(tempDir);
		}
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError("Assertion failed: " + message);
		}
	}

	private static void assertEquals(long expected, long actual, String message) {
		if (expected != actual) {
			throw new AssertionError(message + " -> expected=" + expected + ", actual=" + actual);
		}
	}

	private static void assertEquals(Object expected, Object actual, String message) {
		if (expected == null ? actual != null : !expected.equals(actual)) {
			throw new AssertionError(message + " -> expected=" + expected + ", actual=" + actual);
		}
	}

	private static void assertApprox(double expected, double actual, double tol, String message) {
		if (!Double.isFinite(actual) || Math.abs(expected - actual) > tol) {
			throw new AssertionError(message + " -> expected=" + expected + " +/- " + tol + ", actual=" + actual);
		}
	}
}
