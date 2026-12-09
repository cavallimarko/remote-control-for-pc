namespace RemoteControlForPc.Server.Native;

/// <summary>
/// `RemoteControlForPc.Server.exe --selftest` nudges the pointer a few pixels and puts it back,
/// then writes the result to %TEMP%\remotecontrolforpc-selftest.txt. It checks that SendInput lands on exact pixels.
/// </summary>
internal static class SelfTest
{
    public static void Run()
    {
        var lines = new List<string>();
        int expectedSize = IntPtr.Size == 8 ? 40 : 28;
        lines.Add($"INPUT struct size {SendInputInjector.InputStructSize} (expected {expectedSize}): {(SendInputInjector.InputStructSize == expectedSize ? "ok" : "WRONG")}");

        var inj = new SendInputInjector();
        SendInputInjector.GetCursorPos(out var start);
        bool allOk = true;

        foreach (var (dx, dy) in new[] { (7, 0), (0, 5), (-3, -2), (1, 1), (-1, 0), (0, 1) })
        {
            SendInputInjector.GetCursorPos(out var before);
            inj.MoveBy(dx, dy);
            Thread.Sleep(30);
            SendInputInjector.GetCursorPos(out var after);
            bool ok = after.X == before.X + dx && after.Y == before.Y + dy;
            allOk &= ok;
            lines.Add($"move ({dx},{dy}) from ({before.X},{before.Y}) -> ({after.X},{after.Y}) {(ok ? "ok" : "MISMATCH")}");
        }

        SendInputInjector.GetCursorPos(out var end);
        inj.MoveBy(start.X - end.X, start.Y - end.Y);               // put it back
        Thread.Sleep(30);
        SendInputInjector.GetCursorPos(out var back);
        lines.Add($"restored to ({back.X},{back.Y}), started at ({start.X},{start.Y})");
        lines.Add(allOk ? "RESULT: pass" : "RESULT: fail");

        File.WriteAllLines(Path.Combine(Path.GetTempPath(), "remotecontrolforpc-selftest.txt"), lines);
    }
}
