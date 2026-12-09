using RemoteControlForPc.Core.Protocol;

namespace RemoteControlForPc.Core.Net;

/// <summary>Reads length-prefixed frames from a stream, handling frames split across reads.</summary>
public sealed class FrameReader(Stream stream)
{
    private readonly byte[] _buf = new byte[2 + FrameCodec.MaxLength + 2];
    private int _have;

    /// <returns>The next frame, or null when the peer closed the stream cleanly.</returns>
    /// <exception cref="InvalidDataException">The stream is corrupt.</exception>
    public async Task<Frame?> ReadAsync(CancellationToken ct)
    {
        while (true)
        {
            var status = FrameCodec.TryDecode(_buf.AsSpan(0, _have), out var frame, out int used);
            if (status == FrameCodec.DecodeStatus.Invalid) throw new InvalidDataException("Corrupt frame.");
            if (status == FrameCodec.DecodeStatus.Ok)
            {
                Buffer.BlockCopy(_buf, used, _buf, 0, _have - used);
                _have -= used;
                return frame;
            }

            int n = await stream.ReadAsync(_buf.AsMemory(_have), ct).ConfigureAwait(false);
            if (n == 0) return null;
            _have += n;
        }
    }
}
