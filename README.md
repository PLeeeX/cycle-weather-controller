# Cycle & Weather Ratio Controller (`cycleweather`)

> **日本語の解説・使い方ドキュメント**: [README.ja.md](README.ja.md)

A server-authoritative Fabric mod for **Minecraft 26.x** (Java 25) that lets you customize the Overworld **Day/Night length ratio** (while preserving the exact 24,000-tick full day and fixed 1,000-tick sunrise/sunset phases) alongside a **two-stage weighted weather lottery** with thunder cooldown protection.

## Key Features
- **Total-Preserving Day/Night Ratio**: Adjust day vs. night duration freely while keeping `Day + Sunset(1000t) + Night + Sunrise(1000t) = 24,000` real ticks.
- **Drift-Free Fractional Accumulator**: Smooth sub-tick progression that preserves fractional time across config reloads and live command updates.
- **Two-Stage Weighted Weather Lottery**:
  1. Stage 1: `Clear : Bad Weather` ratio
  2. Stage 2: `Rain : Thunder` ratio (within bad weather)
- **Thunder Cooldown / Consecutive Suppression**: Prevents back-to-back thunderstorms for a configurable number of weather segments.
- **Safe Config Persistence**: Atomic writes with validated `.bak` backups; invalid command or JSON edits are rejected without corrupting your active config.
- **Server-Side Ready**: Works cleanly on dedicated servers even with vanilla clients (all command responses include English fallbacks alongside full `en_us` / `ja_jp` translations).

## Requirements
- **Minecraft**: `26.1` – `26.x` (`>=26.1 <27.0`; verified on `26.3` and built with `26.4.1`)
- **Mod Loader**: Fabric Loader `>=0.18.4`
- **Dependencies**: Fabric API
- **Java**: Java 25+

## Commands (OP / Gamemaster Required)
- `/cycle ratio <dayWeight> <nightWeight>` — Sets Day:Night ratio (preserving fractional accumulator).
- `/cycle config reload` — Validates and reloads `config/cycleweather.json`.
- `/cycle debug status` — Displays active phase, tick rate, accumulator, weather weights, thunder cooldown, last lottery roll, and config health.
- `/weatherweight ratio <clearWeight> <badWeatherWeight>` — Sets Stage 1 Clear:Bad ratio.
- `/weatherweight storm <rainWeight> <thunderWeight>` — Sets Stage 2 Rain:Thunder ratio.
- `/weatherweight cooldown <enabled> [segments]` — Configures thunder cooldown suppression.

## Configuration
Generated automatically at `config/cycleweather.json` (with validated backup `config/cycleweather.json.bak`).

## Building & Verification
```bash
./gradlew clean build
```
Runs compilation, `verifyLogic` (day/night budget math, two-stage lottery distribution, thunder cooldown, backup/validation tests), and builds `build/libs/cycleweather-<version>+mc26.x.jar`.

## AI Assistance Disclosure
This mod was designed, specified, reviewed, and tested by **yatztaki** with coding, documentation, and icon generation assistance from AI tools. All gameplay requirements, mathematical invariants, MC 26.3 cross-version bytecode audits, and in-game verification were directed and validated by the author.

## License
MIT License — see [LICENSE](LICENSE).
