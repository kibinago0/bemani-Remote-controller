using System.Runtime.InteropServices;

namespace BemaniRemote.Receiver;

internal sealed class KeyStateManager
{
    private readonly Dictionary<ushort, int> _pressCounts = new();
    private readonly object _lock = new();

    public void Press(ushort key)
    {
        lock (_lock)
        {
            if (_pressCounts.TryGetValue(key, out var count))
            {
                _pressCounts[key] = count + 1;
                return;
            }

            NativeKeyboard.Send(key, keyUp: false);
            _pressCounts.Add(key, 1);
        }
    }

    public void Release(ushort key)
    {
        lock (_lock)
        {
            if (!_pressCounts.TryGetValue(key, out var count))
            {
                return;
            }

            if (count > 1)
            {
                _pressCounts[key] = count - 1;
                return;
            }

            NativeKeyboard.Send(key, keyUp: true);
            _pressCounts.Remove(key);
        }
    }
}

internal static class KeyCodes
{
    public static bool TryGetVirtualKey(string code, out ushort virtualKey)
    {
        virtualKey = code switch
        {
            "Space" => 0x20,
            "Enter" => 0x0D,
            "Tab" => 0x09,
            "Escape" => 0x1B,
            "ArrowLeft" => 0x25,
            "ArrowUp" => 0x26,
            "ArrowRight" => 0x27,
            "ArrowDown" => 0x28,
            "ShiftLeft" or "ShiftRight" => 0x10,
            "ControlLeft" or "ControlRight" => 0x11,
            "AltLeft" or "AltRight" => 0x12,
            _ => ParseAlphanumericOrFunction(code)
        };
        return virtualKey != 0;
    }

    private static ushort ParseAlphanumericOrFunction(string code)
    {
        if (code.Length == 4 && code.StartsWith("Key", StringComparison.Ordinal) && code[3] is >= 'A' and <= 'Z')
        {
            return code[3];
        }

        if (code.Length == 6 && code.StartsWith("Digit", StringComparison.Ordinal) && code[5] is >= '0' and <= '9')
        {
            return code[5];
        }

        if (code.Length == 7 && code.StartsWith("Numpad", StringComparison.Ordinal) && code[6] is >= '0' and <= '9')
        {
            return (ushort)(0x60 + code[6] - '0');
        }

        if (code.Length is 3 or 4 && code.StartsWith("F", StringComparison.Ordinal)
            && ushort.TryParse(code.AsSpan(1), out var functionKey) && functionKey is >= 1 and <= 12)
        {
            return (ushort)(0x70 + functionKey - 1);
        }

        return 0;
    }
}

internal static class NativeKeyboard
{
    private const uint InputKeyboard = 1;
    private const uint KeyeventKeyup = 0x0002;

    public static void Send(ushort virtualKey, bool keyUp)
    {
        var input = new NativeInput
        {
            Type = InputKeyboard,
            Keyboard = new NativeKeyboardInput
            {
                VirtualKey = virtualKey,
                Flags = keyUp ? KeyeventKeyup : 0
            }
        };

        if (SendInput(1, [input], Marshal.SizeOf<NativeInput>()) != 1)
        {
            throw new InvalidOperationException($"Windows rejected keyboard input (error {Marshal.GetLastWin32Error()}).");
        }
    }

    [StructLayout(LayoutKind.Explicit, Size = 40)]
    private struct NativeInput
    {
        [FieldOffset(0)]
        public uint Type;

        [FieldOffset(8)]
        public NativeKeyboardInput Keyboard;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct NativeKeyboardInput
    {
        public ushort VirtualKey;
        public ushort ScanCode;
        public uint Flags;
        public uint Time;
        public nuint ExtraInfo;
    }

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint count, [In] NativeInput[] inputs, int size);
}
