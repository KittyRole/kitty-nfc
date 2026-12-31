# Kitty NFC-UID

Emulate a custom **NFC-A UID (NFCID1)** on your Android phone — **without root** —
using privileged platform APIs granted via **ADB** or **Shizuku**. Built with
Kotlin and Jetpack Compose (Material 3).

> For legitimate testing and development only. This app emulates the UID your
> own phone presents to a reader; it does **not** write UIDs onto physical
> cards. You are responsible for lawful use.

## Install

[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/KittyRole/kitty-nfc)

Install and update through [Obtainium](https://github.com/ImranR98/Obtainium), or
download the APK from [Releases](https://github.com/KittyRole/kitty-nfc/releases/latest).

## Features

- 📇 Card list — save multiple UIDs, each with a name, note and accent color.
- ▶️ One-tap emulate — tap a card to start/stop presenting its UID to readers.
- 🔐 Two grant paths for `WRITE_SECURE_SETTINGS` — Shizuku (one tap) or ADB
  (copyable command).
- 🧩 Two emulation routes — Android 15+ OEM extension, with a vendor-NCI fallback.
- 🌐 Localized — English and Traditional Chinese (`zh-rTW`).
- 🎨 Material You dynamic theming, light & dark.

## How it works

Modern Android exposes privileged, non-public NFC paths that let an app present
a chosen UID without root:

1. **OEM extension (preferred, Android 15 / API 35+):**
   `NfcAdapter.getNfcOemExtension().emulateNfcTechnologyATag(...)`, reached by
   reflection.
2. **Vendor-NCI fallback:** `NfcAdapter.sendVendorNciMessage(...)` writing the
   listen-mode-A config parameter `LA_NFCID1 (0x33)` via `CORE_SET_CONFIG`, after
   snapshotting the original config so it can be restored.

Both paths require the signature-level permission
`android.permission.WRITE_SECURE_SETTINGS`, which a normal app cannot obtain at
install time. Every reflective call is guarded, so unsupported devices fail
gracefully instead of crashing.

## Device support

| Route            | Devices                                   |
| ---------------- | ----------------------------------------- |
| OEM extension    | Google Pixel on Android 15+               |
| Vendor-NCI       | Samsung / OnePlus / Sony (allow-listed)   |
| Experimental     | Other devices on Android 15+              |
| Unsupported      | Older Android; no known path              |

Standard HCE cannot present a static UID, which is why these privileged paths
exist.

## Granting the permission

### Option A — ADB (always works)

1. Enable **USB debugging** on the phone.
2. Connect it to a computer with `adb`.
3. Run:

   ```sh
   adb shell pm grant io.github.kittyrole.nfc android.permission.WRITE_SECURE_SETTINGS
   ```

### Option B — Shizuku (on-device, one tap)

1. Install and start [Shizuku](https://shizuku.rikka.app/) (via wireless
   debugging or root).
2. In the app, open the permission sheet and tap **Grant via Shizuku**.
3. Approve the Shizuku permission prompt.

## Building

```sh
./gradlew :app:assembleDebug
```

Requirements: JDK 17, Android SDK (compileSdk 36), minSdk 31.

Install and launch on a connected device:

```sh
./gradlew :app:installDebug
adb shell am start -n io.github.kittyrole.nfc/.MainActivity
```

## Credits

The emulation mechanism (OEM extension + vendor-NCI `LA_NFCID1` configuration)
is adapted from the open-source
[PixelCardEmulator](https://github.com/realtvop/PixelCardEmulator) project.

## License

Released under the [MIT License](LICENSE).
