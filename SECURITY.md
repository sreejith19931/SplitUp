# Security policy

## Supported versions

Security fixes go into the current build on `main` and the next release.
Older alpha and pre-release builds are not supported.

| Version | Supported |
|---|---|
| 1.7.x (current build) | Yes |
| 1.6.x and older | No |

## Report a vulnerability privately

Please do **not** open a public GitHub issue for a security problem.
Use either of these private channels:

1. GitHub's private vulnerability reporting:
   https://github.com/sreejith19931/SplitUp/security/advisories/new
2. Email **sreejith19931@gmail.com** with a short description and, if you can,
   steps to reproduce.

Never send passwords, signing keys, keystores, Firebase service account files,
`google-services.json`, or other secrets. Describe where you saw a secret
instead of copying it.

Please include:

- the SplitUp version and versionCode (Settings → About),
- the Android version and phone model,
- what an attacker could do, and the steps you took,
- whether you tested on a release APK, the Play build, or a local debug build.

## What is in scope

- The Android app (`com.finance.splitup` and `com.finance.splitup.debug`).
- `firestore.rules` and `storage.rules`.
- The website in `landing/`, including the push relay at `landing/api/notify.js`.
- The CI and release workflows in `.github/workflows/`.

Out of scope: findings that only work on a rooted device with an unlocked
bootloader, missing SPF/DMARC records, and reports from automated scanners
without a concrete, reproducible issue.

## What to expect

- Acknowledgement within 7 days.
- A fix or a mitigation plan for confirmed issues as soon as practical; the
  app is maintained by one person, so please be patient.
- Credit in the release notes if you want it, or anonymity if you prefer.
