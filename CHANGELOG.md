# Changelog

All notable changes to **Cycle & Weather Ratio Controller** (`cycleweather`) are documented in this file.

## [1.0.0+mc26.x] - 2026-12-22
### Added
- Total-preserving Day/Night ratio controller keeping 24,000 real ticks per full day and fixed 1,000-tick sunrise/sunset phases.
- Fractional tick accumulator preserved across live command updates and config reloads.
- Two-stage weighted weather lottery (`Clear:Bad` -> `Rain:Thunder`) with configurable thunder cooldown / consecutive suppression.
- Validated JSON config (`config/cycleweather.json`) with `.bak` backup and atomic writes.
- OP-only `/cycle` and `/weatherweight` commands with English fallback text (`translatableWithFallback`) and `en_us` / `ja_jp` translations.
- Automated `verifyLogic` verification suite and MC `26.3` cross-version bytecode audit compliance.
