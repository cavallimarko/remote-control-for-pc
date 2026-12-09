# RemoteMouse

Use an Android phone as a touchpad and keyboard for a Windows PC over local Wi-Fi.

```
android/   Kotlin + Jetpack Compose app (touchpad, keys, media, settings)
windows/   .NET tray app (RemoteMouse.Server), shared core (RemoteMouse.Core), tests, dev server
docs/      wire protocol spec
protocol/  byte-exact test vectors both sides must pass
scripts/   interop test: real Android client against the real Windows server
```

How it works: the PC runs a small tray app that listens on TCP 47800 (TLS) and UDP 47801. The phone pairs once, by scanning a QR code the PC shows (or by typing the PC's address and confirming a 6-digit code on both screens). Pointer motion goes over encrypted UDP; clicks, keys and text go over TLS. The server only ever turns messages into mouse and keyboard input, never commands. Details in [docs/protocol.md](docs/protocol.md).

## Build and test

Windows server (.NET 9 SDK):

```powershell
dotnet test windows/RemoteMouse.sln
dotnet run --project windows/RemoteMouse.Server
dotnet run --project windows/RemoteMouse.Server -- --selftest   # nudges the pointer a few pixels and writes the result to %TEMP%\remotemouse-selftest.txt
dotnet run --project windows/RemoteMouse.Server -- --selftest-mdns  # registers the mDNS service and checks a real query finds it (%TEMP%\remotemouse-mdns-selftest.txt)
```

Android app (JDK 17+, Android SDK with platform 36):

```powershell
cd android
./gradlew testDebugUnitTest assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
```

Interop test (needs both toolchains; touches no real pointer and opens no firewall port):

```powershell
powershell -ExecutionPolicy Bypass -File scripts/interop-test.ps1
```

If you change the protocol, regenerate the shared vectors with `UPDATE_VECTORS=1 dotnet test windows/RemoteMouse.sln`, then update the Kotlin side until `VectorsTest` passes.

## Status

Working and tested:

* Protocol, pairing, TLS, encrypted UDP motion, held-input release when the phone disconnects or goes quiet (60 .NET tests, loopback end-to-end tests with real TLS and UDP).
* Windows `SendInput` injection, verified on a multi-monitor setup with a monitor at negative coordinates.
* The Android client against the real Windows server (pair by token, pair by code, reconnect, pin mismatch, unknown device).
* Gesture engine, keyboard and text handling, QR link parsing, discovery parsing and matching (57 JVM unit tests).
* Automatic discovery: the PC announces `_rmouse._tcp` through Windows' own mDNS responder; `--selftest-mdns` registers it and checks a real multicast query gets the right answer.

Written and compiling, but not yet run on a phone or the Windows tray UI (this includes the phone's `NsdManager` browsing, which has only been unit-tested for parsing):

* The Compose screens (connect, pad, keys, media, settings) and the tray UI (pairing window, device list). Check them on a real device before trusting layout and touch feel; sensitivity constants in `GestureEngine.kt` are first guesses.

Not built yet:

* Fallback to TCP when UDP is blocked by the network.
* Installer, firewall rule, code signing, app icon. On first run Windows asks to allow the app on the network; allow it on Private networks only.
* Elevated windows (needs a `uiAccess` build), lock screen and UAC prompts.
* Right-edge scroll strip, three-finger swipes, Bluetooth HID mode.
* "Remote Mouse" is a placeholder name; it is also an existing commercial product, so pick another before publishing.
