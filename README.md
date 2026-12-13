# Remote Control for PC

Use an Android phone as a touchpad and keyboard for a Windows PC, over local Wi-Fi or over Bluetooth.

```
android/    Kotlin + Jetpack Compose app (touchpad, keys, media, settings, Bluetooth mode)
windows/    .NET tray app (RemoteControlForPc.Server), shared core, tests, dev server, WiX installer
docs/       wire protocol spec
protocol/   byte-exact test vectors both sides must pass
scripts/    interop test, installer build, icon generator, dev signing certificate
```

**Wi-Fi mode.** The PC runs a small tray app that listens on TCP 47800 (TLS) and UDP 47801 and announces itself with mDNS. The phone pairs once, by scanning a QR code the PC shows (or by picking the PC from the list and confirming a 6-digit code on both screens). Pointer motion goes over encrypted UDP, or over TCP when a network blocks UDP; clicks, keys and text go over TLS. The server only ever turns messages into mouse and keyboard input, never commands. Details in [docs/protocol.md](docs/protocol.md).

**Bluetooth mode.** The phone registers as a Bluetooth mouse and keyboard (Android 9+), so nothing has to be installed on the PC. Limits: typed text covers US-layout ASCII only, and the pointer goes through Windows' normal mouse acceleration.

Gestures: tap clicks, two fingers scroll, two-finger tap right-clicks, three-finger tap middle-clicks, tap-then-drag drags, one finger along the right edge scrolls, three-finger swipe up/down/left/right is Task View / Show desktop / previous / next virtual desktop.

## Build and test

Windows (.NET 9 SDK):

```powershell
dotnet test windows/RemoteControlForPc.sln
dotnet run --project windows/RemoteControlForPc.Server
dotnet run --project windows/RemoteControlForPc.Server -- --selftest       # nudges the pointer a few pixels, result in %TEMP%\remotecontrolforpc-selftest.txt
dotnet run --project windows/RemoteControlForPc.Server -- --selftest-mdns  # registers the mDNS service and checks a real query finds it (%TEMP%\remotecontrolforpc-mdns-selftest.txt)
```

Android (JDK 17+, Android SDK with platform 36):

```powershell
cd android
./gradlew testDebugUnitTest assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
```

Interop test: the real Android client against the real Windows server over loopback. It touches no real pointer and opens no firewall port.

```powershell
powershell -ExecutionPolicy Bypass -File scripts/interop-test.ps1
```

If you change the protocol, regenerate the shared vectors with `UPDATE_VECTORS=1 dotnet test windows/RemoteControlForPc.sln`, then update the Kotlin side until `VectorsTest` passes.

## Installer

```powershell
powershell -ExecutionPolicy Bypass -File scripts/build-installer.ps1
```

Produces `windows/Installer/bin/Release/RemoteControlForPc-Setup.msi`: a self-contained build (no .NET needed), a Start menu shortcut, and Windows Firewall rules for TCP 47800 and UDP 47801 on the **Private** profile and **local subnet** only. Without the installer, Windows asks to allow the app on first run; allow it on Private networks only.

To control windows that run as administrator, build with `-UiAccess -CertThumbprint <thumbprint>`. Windows only starts a uiAccess program that is signed with a certificate the PC trusts and installed under Program Files. `scripts/dev-signing-cert.ps1` (run as administrator) creates and trusts a development certificate; use a real code-signing certificate for anything you hand to other people. The lock screen and UAC prompts stay out of reach either way.

## Releases and auto-update

Pushing a tag such as `v0.2.0` runs `.github/workflows/release.yml`, which tests, builds the signed Android APK and the Windows MSI, and publishes them as a GitHub Release. The version comes from the tag. The apps update themselves from the latest release:

* **Windows**: checks 20 seconds after start and every 6 hours, and via the tray menu's "Check for updates". It shows a balloon; clicking it asks to install, downloads the MSI (checked against GitHub's SHA-256), quits, and Windows Installer upgrades it (administrator approval) and the app restarts.
* **Android**: checks on every app start. A banner on the connect screen (and Settings, with a manual check) downloads the APK and opens Android's installer. Android always asks you to confirm, and the first time asks you to allow installs from this app.

One-time setup: Android only installs an update over the old app if it is signed with the same key, so create a keystore and add the repository secrets listed at the top of the workflow file (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`). Keep the keystore backed up. Versions already installed from the first build (0.1.0, debug-signed) have to be reinstalled once by hand. The MSI is not code-signed, so Windows SmartScreen may warn on a manual install.

## Status

Checked by running it:

* Protocol, pairing, TLS, encrypted UDP motion, the TCP fallback, held-input release when the phone disconnects or goes quiet: 61 .NET tests, including loopback tests with real TLS and UDP.
* Windows `SendInput` injection, on a multi-monitor setup with a monitor at negative coordinates.
* The real Android client against the real Windows server (`scripts/interop-test.ps1`): pairing by token and by code, reconnect, pin mismatch, unknown device, UDP and TCP-fallback motion.
* Gesture engine, keyboard and text handling, discovery matching, the Bluetooth HID descriptor and key tables: 78 JVM unit tests.
* mDNS announcement, answered by a real multicast query (`--selftest-mdns`), also from the published single-file build.
* The MSI builds and its firewall, shortcut and version tables are correct (read-only inspection).
* The Android app on an Android 15 emulator (loopback dev server, no real pointer moved): it launches without crashing; pairing through the address dialog and the approval code; reconnecting from the saved PC after an app restart (encrypted storage); a tap, a drag and an edge drag arrive as a click, pointer movement and scroll; typing and Backspace arrive; the Pad, Keys and Settings screens render; the TCP fallback engages (the emulator cannot forward UDP); and the Bluetooth screen registers the HID service with the emulator's Bluetooth stack and reaches its ready state.

Never run on a physical phone, a real network or an installed copy:

* Touch feel on a real screen with real fingers: the sensitivity constants in `GestureEngine.kt` are first guesses, and multi-finger gestures (two-finger scroll, three-finger swipes) were only unit-tested, not driven on a screen. The Media tab was not opened.
* The tray window (pairing, device list).
* Phone-side discovery (`NsdManager`): an emulator has no mDNS peers. Some routers filter multicast between devices.
* Actually connecting over Bluetooth to a PC (`BtHidController`): the emulator has no host to connect to, and Bluetooth HID support varies by phone vendor.
* The MSI installing, and the uiAccess build starting.

Not done:

* Lock screen and UAC prompts (the secure desktop) cannot be controlled by a normal app, so in Wi-Fi mode the Enter button does nothing on the Windows sign-in screen. Bluetooth mode is a real keyboard to Windows and works there (Enter to open the password box; type the PIN or password with the Keys tab).
* No Play Store or release signing setup for the Android app (debug APK only).
