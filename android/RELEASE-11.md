# android.11 release notes (signing + size)

## Signing plan (owner custody decision pending)
- Current: debug-signed APKs from CI. No keystore committed, ever.
- Plan: owner generates release keystore offline (`keytool -genkeypair`),
  backs it up (password manager + offline copy), adds base64 keystore +
  passwords as GitHub Actions secrets (LH_KEYSTORE_B64, LH_KEYSTORE_PASS,
  LH_KEY_ALIAS, LH_KEY_PASS). Workflow decode step + signingConfig read
  env only. Workflow-file edit must go via cloud browser (Muse GitHub App
  lacks `workflows` permission). Until then debug-signed stays; sideload
  upgrades require same signature, so switching keys = reinstall.

## APK size / ABI split
- Universal APK ~262MB: arm64 Bun + x86_64 Bun (emulator) + server bundle.
- ABI splits (arm64 phone ~180MB est., x86 emulator variant) are blocked
  on workflow change: current workflow copies `app-debug.apk`; splits emit
  `app-arm64-v8a-debug.apk` etc. and the Name/Release steps must publish
  both. Gradle splits config alone would break CI naming. Do splits +
  workflow edit together via cloud browser in the signing pass.
