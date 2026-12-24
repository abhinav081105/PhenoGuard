# PhenoGuard project review

## Bottom line
This is a substantial, unusually complete Android prototype rather than a thin mock-up. It combines a real Compose app, local usage analysis, parental/child workflows, device controls, reporting, and a Firebase relay. The strongest evidence is the breadth of implementation across `app/src/main/java/com/phenoguard/app/` and the screenshots in `docs/screenshots/`. It is not yet convincingly validated as a final-year research product: the claimed TensorFlow Lite model is absent, tests are sparse relative to the feature surface, and the remote-service/demo security story needs careful cleanup before presentation or release.

## What it does
- Parent/child experiences: Compose dashboards, child usage/insights, settings, family monitoring, alerts, wellness and timeline screens (`ui/screens/`, `ui/child/`).
- Usage collection and local persistence: Android UsageStats wrapper, Room records/alerts/moods/reports, export/transfer (`data/collector/`, `data/local/`, `data/transfer/`).
- Controls: Child Mode foreground service, alarms, Device Admin, bedtime scheduling, tamper alerts (`service/`, `admin/`, `data/local/schedule/`). Android's OS limits still apply; this is not tamper-proof parental control.
- Pairing and remote channel: in-person code/verifier and signed policy code (`FamilyCrypto.kt`, `PairingManager.kt`, `PolicyCodec.kt`), with Firebase child-state/command services (`remote/cloud/`).
- Analysis: feature extraction, baselines/insights, forecasting, rewards and weekly report, plus an ML classifier/XAI path (`domain/`, `ml/`).

## Assessment
**Strengths:** sensible separation of UI, data and domain logic; many reusable Compose components and shared theme tokens; offline-first local data; explicit privacy intent; layered controls; meaningful product flow and polished screenshot evidence. The code includes pure-JVM test coverage of bedtime math, rewards and weekly-report behavior (`ScheduleAndRewardTest.kt`, `ChildReportParsingTest.kt`) plus one Android pipeline test (`ChildReportPipelineTest.kt`). This provides a solid base for a demo and an explainable architecture discussion.

**Important gaps / risks:**
1. **TFLite claim is not supported by the checked-in project.** `TFLiteRiskClassifier.kt` attempts to load `assets/model.tflite`, then silently uses a hand-coded calibrated scoring fallback. No `.tflite` file or training pipeline/artifact was found; `ml_pipeline/` contains only `check_env.py`. Unless the model is supplied externally, describe this accurately as a heuristic fallback, not validated on-device ML. Add a reproducible training/data/evaluation workflow, model and feature-schema versioning, held-out metrics, and tests—or remove the TFLite claim.
2. **Remote setup is an external dependency, not verified by source.** `CloudFamily.kt` has a fixed Realtime Database URL; README requires anonymous auth and a deployed database/rules configuration. Existing build/install logs show successful debug build and install (`build_log.txt`, `install_log.txt`), but do not establish Firebase connectivity or secure rules. Validate a fresh test family end-to-end, check least-privilege rules, and use a separate demo Firebase project. The app's Firebase config is present; do not commit production credentials/config in public history. The build also includes a shared preset family key for parent/child demo flavors in `app/build.gradle.kts`; ensure this is debug-demo-only and cannot ship in standard/release variants.
3. **Pairing verifier is short.** Codes are 8 Crockford-base32 characters and the displayed confirmation is four characters (`FamilyCrypto.kt`). Good for typo detection in a controlled pairing flow, but avoid presenting the verifier as strong authentication against active guessing; rate-limit attempts and expire/clear transient pairing state, and document the threat model.
4. **Tests do not match feature breadth.** Three test source files exist. There are no evident tests for pairing/policy tampering, usage event reconstruction and rollover, worker/service recovery, permission denial, Firebase failure/rules, or Compose navigation/accessibility. The log proves `assembleDebug`, not a successful test suite. `connectedDebugAndroidTest` requires a device/emulator and is not evidenced by these logs.
5. **Known incomplete product items are documented.** Per-app blocking is partial; setup-stage recovery and exit confirmation are partial. These are honestly listed in README and the roadmap (`docs/ROADMAP_ADDONS.md`). Better to finish a narrow, demonstrable slice than add more breadth.
6. **Release hardening is not done.** Release minification is disabled in `app/build.gradle.kts`; there are multiple flavors and a release signing keystore in the project. Keep signing material out of source control and rotate it if it has ever been shared. Do not make a public release until credentials, Firebase rules, variant boundaries, privacy disclosures, and release signing are audited. I did not inspect secret values.

## Status evidence
- Existing `build_log.txt` ends in `BUILD SUCCESSFUL` for `assembleDebug`; `install_log.txt` says installation succeeded on one device. These are historical logs, not a fresh build or proof of runtime behavior.
- The source has unit and instrumentation test files, but the available build log does not show `testDebugUnitTest` or `connectedDebugAndroidTest` results.
- README's own checklist marks per-app limits and onboarding recovery/edge cases partial. Roadmap identifies accessibility, per-app limits, report depth, reliability visibility and UI tests as follow-on work.

## Prioritised next steps
1. **Make the ML claim defensible:** either check in/reproduce the actual model plus dataset provenance and evaluation, or rename the fallback as a heuristic and demonstrate it against a transparent baseline. Add tests for feature scaling and classifier output.
2. **Run a verification pass on a disposable emulator/device:** unit tests, Android pipeline test, then parent/child pairing, usage-access denial/grant, reboot/Doze/bedtime, location opt-in/off deletion, Firebase outage, and tampered policy token. Capture results, not just screenshots.
3. **Secure the demo/release boundary:** remove shared demo family key from release-capable variants; verify Firebase auth/rules and database URL; inspect repository tracking/status for config and keystore exposure without printing their contents; rotate any exposed signing/config secrets as appropriate.
4. **Finish one clear scope item:** per-app limit enforcement is the most visible functional gap; alternatively finish resumable setup. Add focused tests before UI polish.
5. **Prepare the viva evidence:** one architecture diagram, data-flow/privacy diagram, measured test matrix, limitations (Android background/device-admin constraints), and honest model metrics. Avoid claiming device-owner-level control or clinically meaningful risk prediction without evidence.

## Review limits
Read-only source/document/log review only. No project files were modified, no new build or tests were run, and secret/config/keystore contents were not opened. Findings describe checked-in code and historical logs, not live-device verification.
