# PhenoGuard

Parental screen-time control + digital-wellbeing analysis for Android.

All analysis runs on the device. The only network use is the **paired-device
channel**: a Realtime Database node keyed by the family key that the two phones
derive during an in-person pairing handshake. There is no account, no ads, and
no server that sees anything until a parent and child deliberately pair.

---

## 1. What it does

**Parent device**

- Understands the day: screen time vs. a daily goal, an on-device risk score
  (TFLite) with an explainable breakdown of the drivers, and a next-day forecast.
- **Child tab — live supervision:** what the child is using right now, minutes
  used vs. limit, today's app breakdown, the last seven days, and quick actions
  (set limit / start session / lock now).
- **Child location:** map pin, accuracy, freshness, and "open in Maps" — only
  while the child has sharing switched on.
- Controls the child device: timed Child Mode sessions, daily limit, bedtime
  window, remote lock, pairing.
- Gets told what happened: limit reached, bedtime started, and tamper alerts
  when Device Admin is switched off.
- Keeps a local privacy receipt (row counts, exported through the share sheet).

**Child device**

- Two views, "Today" and "Insights": minutes left, today's usage vs. limit, own
  per-app time, the last seven days, streak and level.
- No navigation bar, no settings, no way to extend the limit from that screen.
- Gentle amber warning in the last 15 minutes — never red, never a scolding.
- "I'm done for now" only offers *stricter* choices (put the phone down, or lock
  it early). It cannot end a parent's session.
- **Location sharing is the child's own switch**: off by default, requires the OS
  permission, and turning it off deletes the shared pin so the parent cannot see
  a stale location.

---

## 2. Architecture

```
app/src/main/java/com/phenoguard/app
├── admin/            Device Admin, child-mode alarm, tamper detection
├── data/
│   ├── collector/    UsageStatsManager wrapper (event-accurate screen time)
│   ├── local/
│   │   ├── dao, entity, database   Room (daily records, moods, reports)
│   │   ├── onboarding              role + setup state
│   │   ├── pairing                 two-way pairing + signed policy codes
│   │   ├── schedule                bedtime window maths
│   │   └── settings                guardian / wellbeing / family / location prefs
│   └── transfer/     share-sheet report import/export
├── domain/
│   ├── evaluators/   baseline, insights, streaks, mood correlation, nudges
│   ├── extractor/    behavioural feature vector from raw events
│   ├── predictive/   next-day forecast
│   ├── report/       7-day report series
│   └── rewards/      points / level / streak engine
├── ml/               TFLite risk classifier + XAI attribution
├── notifications/    all notification channels and posts
├── remote/
│   ├── cloud/        CloudFamily (RTDB transport) + CloudChildService (uplink)
│   └── location/     one-shot fix via LocationManager (no Play Services)
├── service/          ChildModeService (foreground enforcement + countdown)
├── ui/               Compose: tokens, components, screens, onboarding, child
└── workers/          WorkManager periodic analysis, wind-down
```

Key rules the code follows:

- **Single source of colour.** `ui/theme/Tokens.kt` holds light and dark
  palettes; screens read `PhenoColors` / `PodColors`. No screen hard-codes a
  hex value, so appearance cannot drift.
- **Rules live outside the UI.** `RewardEngine`, `WeeklyReport`,
  `BedtimeSchedule` and `FamilyCrypto` are pure and unit-tested; screens only
  render their output.
- **Enforcement is layered.** Foreground service → exact alarm → Device Admin
  lock. Each layer degrades gracefully and the Family screen shows which one is
  active.

### Appearance

Light, dark and "match system" are available in **Settings → Appearance** and
take effect immediately (the palette is a `CompositionLocal`, so no restart and
no duplicated literals).

---

## 3. Pairing (offline, two-way)

There is no server, so pairing uses an out-of-band handshake — the same idea as
the numeric comparison in Bluetooth:

1. Parent: **Settings → Pairing → Generate code** → e.g. `K7QM-3XPD` (8 base32
   characters, 10-minute lifetime).
2. Child: **Enter code** and type it.
3. Both devices derive the same 128-bit family key with
   `HMAC-SHA256(code, "PhenoGuard/family-key/v1")`.
4. The child screen shows a 4-character verifier derived from that key. The
   parent types it back. Only a match completes the pairing.

This is why pairing can no longer "succeed" with an arbitrary code: the
verifier is a real check value over the shared secret, and the raw code is never
stored — only the derived key.

### Sending limits ("remote commands")

After pairing, the parent can build a **policy code**: a JSON payload
(daily limit, bedtime on/off, bedtime start/end) signed with the family key
(`HMAC-SHA256`, truncated) and encoded as `PG1.<payload>.<mac>`. The child pastes
it once in Settings. A tampered or foreign token fails signature verification and
is rejected without being partially applied.

---

## 4. Build and run

```bash
# Debug APK
./gradlew assembleDebug

# Unit tests (pure JVM: schedule, rewards, report)
./gradlew testDebugUnitTest

# On-device test of the report pipeline (needs a connected phone/emulator)
./gradlew connectedDebugAndroidTest
```

Requirements: JDK 17, Android SDK 34, a device/emulator on API 26+.

### Firebase (only for the paired-device channel)

`app/google-services.json` is already in the project. In the Firebase console
(`phenogaurd`) check two things:

1. **Authentication → Sign-in method → Anonymous** is enabled.
2. A **Realtime Database** exists. If it was created outside `us-central1`, paste
   its URL into `DB_URL` in `CloudFamily.kt`; the default instance is used when
   that constant is blank/invalid for your region.

Suggested starting rules (each family only ever knows its own node id, which is
derived from the 128-bit family key):

```json
{
  "rules": {
    "families": {
      "$familyId": {
        ".read": "auth != null",
        ".write": "auth != null"
      }
    }
  }
}
```

First-run checklist on a real phone:

1. Grant **Usage access** (Settings → Apps → Special access → Usage access).
2. Accept the notification permission prompt (Android 13+).
3. Parent: create the profile and 4-digit PIN.
4. Enable **Device Admin** — without it the app can notify but cannot lock.
5. Run **Live analysis** once so the dashboard has a record.
6. Parent: Settings → Pairing → **Generate code**; child: Pod → **Connect** →
   type the code → child reads the 4-character verifier back → parent confirms.
7. Child: turn on **Share my location** (asks for the OS location permission).

---

## 5. Honest status of the feature checklist

| # | Feature | Status |
|---|---------|--------|
| 1 | Real pairing handshake | **Done** — two-way handshake with verifier (was: any 6 digits accepted) |
| 2 | Remote commands + child live data | **Done** — RTDB channel: live state (15 s), report (5 min), commands (lock / limit / session) |
| 2b | Parent sees the child's activity | **Done** — Child tab: current app, today's usage, per-app bars, 7-day chart |
| 2c | Location sharing | **Done** — child-controlled toggle, 60 s fixes, map + accuracy + "open in Maps" |
| 3 | Usage tracking accuracy, midnight rollover, reboot persistence | **Done** — event-reconstructed screen time per exact window, self/launcher/system UI excluded, per-day rows keyed by date |
| 4 | Child-mode lock enforcement + amber warning | **Done** — service locks at expiry, 15/5-minute warnings once per session |
| 5 | Notifications | **Done** — limit reached, bedtime, tamper; raised by the enforcing device |
| 6 | App-level limits | **Partial** — per-app usage is reported to the parent; per-app *blocking* needs an Accessibility/overlay path (see roadmap) |
| 7 | Bedtime / schedule mode | **Done** — wrap-aware window, one lock per night, configurable in Settings |
| 8 | Parent restyle | **Done** — both sides share the same palette and component language |
| 9 | Setup interruption recovery | **Partial** — role and PIN persist, so a killed setup resumes at the right stage; explicit stage machine not added |
| 10 | Onboarding edge cases | **Partial** — back is intercepted, skip is impossible; no exit confirmation dialog |
| 11 | Rewards backend | **Done** — deterministic points/level/streak engine with tests |
| 12 | Weekly report | **Done** — fixed seven-day series with empty days preserved |
| 13 | Tamper detection | **Done** — `onDisabled`/`onDisableRequested` recorded and surfaced in-app |

Known platform limits (worth stating in a viva):

- Android Safe Mode always disables Device Admins; no third-party app can
  prevent that.
- A device owner via ADB provisioning would harden this further; a normal
  installed app cannot become a kiosk on its own.
- Background activity starts are restricted on Android 10+, so per-app blocking
  needs a user-granted overlay permission (roadmap item).
- A location foreground service needs the permission granted and the app in the
  foreground when the service starts; after a reboot the service restores its
  data-sync role and location resumes on the next app launch.

---

## 6. Privacy model

- Usage access is metadata only: package names and timestamps, never content.
- Risk scoring runs locally; the model file ships in the APK.
- The network path exists for **one** purpose: `families/<familyId>/child/*`,
  where `familyId` is a SHA-256 of the 128-bit family key. Nothing is written
  there until a device is paired, and the relay never sees the key itself.
- Location is **opt-in on the child device**. Turning sharing off removes the
  node, so the parent cannot see a stale pin.
- Reports can also move by the share sheet (fully offline), and are filtered by
  the family key.
- Debug builds run a StrictMode policy + a main-thread watchdog so accidental
  disk/network work on the UI thread is logged, not shipped.
"# PhenoGuard" 
