# PhenoGuard — roadmap and add-on suggestions

Everything below is scoped so a final-year student can finish it, demo it, and
defend it in a viva. Ordered by value for the project, not by difficulty.

## Tier 1 — high value, low risk

### 1. Per-app limits with an overlay (completes checklist #6)
- Data layer is already there (`UsageStatsHelper.queryAppUsage`).
- Add `AppLimitStore` (package → daily cap), a per-app progress list in the
  parent dashboard, and enforcement in `ChildModeService`: every 5 s read the
  foreground package, and when a capped app exceeds its cap, show a blocking
  overlay.
- Overlay needs `SYSTEM_ALERT_WINDOW` (user-granted) **or** a full-screen
  notification; the app can fall back to locking the device.
- Viva angle: explain why Android 10+ blocks background activity starts, and why
  an overlay is the only honest path without Accessibility.

### 2. Setup stage machine (completes #9 and #10)
- Persist `SetupStage { ROLE, PROFILE, ADMIN, PAIRING, DONE }` next to the role.
- On launch, resume exactly where the parent stopped; add an "are you sure you
  want to leave setup?" dialog on back.

### 3. Weekly report depth
- Add a per-day breakdown view (tap a bar → apps for that day).
- Export the seven days as CSV (the exporter already exists for records).

### 4. Accessibility text pass
- TalkBack labels on the ring, bars and cards; `contentDescription` for the
  timer. Cheap marks, and examiners ask.

## Tier 2 — strong differentiators

### 5. Focus mode (parent and child agree to a session)
- "25 minutes, no social apps": reuse the policy-code channel so the child can
  *request* focus time and the parent can approve. Rewards points for completed
  focus blocks feed the existing level engine.

### 6. Multi-child families
- Pairing already stores one family key; extend to N child devices with a
  device label per pairing (`PairingManager` is a single record today).
- Dashboard becomes a family list → tap a child → that child's report.

### 7. Offline QR pairing (no typing)
- Encode the 8-character code as a QR image with a small pure-Kotlin encoder,
  scan with CameraX + ML Kit. Keeps the no-internet story.

### 8. Anomaly alert instead of a hard limit
- Use the existing behavioural features to detect a *change* ("3 late nights in a
  row") and notify the parent instead of silently capping. This is what makes the
  ML part feel purposeful rather than decorative.

### 9. Explainability that a parent can act on
- Map each XAI driver to one concrete suggestion ("late-night use → enable
  bedtime lock"), with a one-tap "apply" that writes the setting. This closes the
  loop between analysis and control.

## Tier 3 — polish and credibility

### 10. Screenshot-ready design pass
- Motion: shared-element transitions between dashboard and detail screens.
- Empty, loading and error states for every card (some exist already).
- A single "house style" for section headers, numbers and dividers.

### 11. Instrumented UI tests
- `androidTest` with Compose test rules: pairing verifier rejects a wrong code,
  bedtime window locks once, child screen has no navigation.

### 12. Battery and reliability report
- Show WorkManager's last run and the foreground service state in Settings, so
  the "does it survive Doze?" question has a visible answer on the device.

---

## Suggested viva talking points

1. **Why no internet permission?** Because the threat model (a child's behavioural
   data) is worse than the convenience of cloud sync; it also makes tampering with
   the privacy claim impossible.
2. **Then how do two devices pair?** Out-of-band handshake with a derived family
   key and a verifier — the same trust model as Bluetooth numeric comparison.
3. **What stops a child cancelling the limit?** Layered enforcement (service →
   alarm → Device Admin), the child UI has no privileged action, and tamper
   detection reports the moment Device Admin is removed.
4. **Why is the risk score explainable?** Attribution is computed from the same
   feature vector as the classifier, so the parent sees *why*, not just a number.
5. **What would you do with another semester?** Per-app overlay blocking,
   multi-child support, and QR pairing (Tier 1–2 above).
