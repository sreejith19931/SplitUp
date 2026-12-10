# SplitUp release checklist

Use this list for every build that goes to testers or to Play. Gap #43.

## 1. Before the build

- [ ] Version bumped in `app/build.gradle.kts`: `versionCode` +1, `versionName` set.
      Play rejects a `versionCode` that was uploaded before.
- [ ] `CHANGELOG.md` has a section for the new version.
- [ ] `docs/play-console-releasenotes-<version>.txt` matches the build.
- [ ] `docs/play-console-submissions.md` numbers copied again if the SDK or code changed.
- [ ] `keystore.properties` is present locally and NOT staged (`git status`).
- [ ] Unit tests green: `./gradlew testDebugUnitTest`.

## 2. Build

- [ ] `./gradlew assembleRelease bundleRelease`
- [ ] `apksigner verify --print-certs "app/build/outputs/apk/release/SplitUp v<version>.apk"`
- [ ] The certificate SHA-256 is the release key (`20:DF:F4:97…`), not a debug key.

## 3. Install check on a phone

- [ ] `adb install -r` the signed APK (same signature keeps the data).
- [ ] App starts to the dashboard with no `FATAL EXCEPTION` in logcat.
- [ ] Version shown in the app matches `versionName` / `versionCode`.
- [ ] One group expense, one settlement, one receipt scan tried by hand.

## 4. Play

- [ ] Upload the `.aab`, not the APK.
- [ ] Release notes pasted from `docs/play-console-releasenotes-<version>.txt`.
- [ ] Data safety answers still correct if a permission changed.
- [ ] Closed testing track first, then production.

## 5. After

- [ ] Tag the commit (`git tag v<version>`) — the release workflow builds and
      refuses to publish when the signing secrets are missing.
- [ ] Keep a copy of the keystore and its passwords off this machine.

Note: the release workflow fails on purpose when `SIGNING_KEY_BASE64` is absent,
so an unsigned file can never be attached to a GitHub release.
