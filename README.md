# RemoteMouse

Use an Android phone as a touchpad and keyboard for a Windows PC over local Wi-Fi.

```
android/   Kotlin + Jetpack Compose app
windows/   .NET tray server (RemoteMouse.Core, RemoteMouse.Server, tests)
docs/      protocol spec
protocol/  shared byte fixtures both sides must pass
```

The design and research are in the published plan; the wire format is in [docs/protocol.md](docs/protocol.md).

## Windows server

Requires the .NET 9 SDK.

```powershell
dotnet test windows/RemoteMouse.sln
dotnet run --project windows/RemoteMouse.Server
```

## Status

Early development. See git history for what exists.
