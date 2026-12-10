using System.Collections.Concurrent;
using System.Diagnostics;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using BemaniRemote.Receiver;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        using var receiver = new Receiver();
        using var window = new ConnectionWindow();
        window.Run();
    }
}

internal sealed class Receiver : IDisposable
{
    private const int Port = 27272;
    private readonly TcpListener _listener = new(IPAddress.Loopback, Port);
    private readonly KeyStateManager _keyStates = new();
    private readonly CancellationTokenSource _shutdown = new();
    private readonly List<Task> _clientTasks = [];
    private readonly Task _acceptTask;

    public Receiver()
    {
        _listener.Start();
        _acceptTask = AcceptClientsAsync();
    }

    public void Dispose()
    {
        _shutdown.Cancel();
        _listener.Stop();
        try
        {
            _acceptTask.Wait(TimeSpan.FromSeconds(1));
            Task.WhenAll(_clientTasks).Wait(TimeSpan.FromSeconds(1));
        }
        catch (AggregateException)
        {
        }
        _shutdown.Dispose();
    }

    private async Task AcceptClientsAsync()
    {
        try
        {
            while (!_shutdown.IsCancellationRequested)
            {
                var client = await _listener.AcceptTcpClientAsync(_shutdown.Token);
                _clientTasks.RemoveAll(task => task.IsCompleted);
                _clientTasks.Add(HandleClientAsync(client, _keyStates, _shutdown.Token));
            }
        }
        catch (OperationCanceledException) when (_shutdown.IsCancellationRequested)
        {
        }
        catch (SocketException) when (_shutdown.IsCancellationRequested)
        {
        }
        catch (ObjectDisposedException) when (_shutdown.IsCancellationRequested)
        {
        }
    }

    private static async Task HandleClientAsync(TcpClient client, KeyStateManager keyStates, CancellationToken cancellationToken)
    {
        using (client)
        {
            var pressedKeys = new HashSet<ushort>();
            try
            {
                await using var stream = client.GetStream();
                using var reader = new StreamReader(stream);
                while (await reader.ReadLineAsync(cancellationToken) is { } line)
                {
                    if (line == "all")
                    {
                        foreach (var key in pressedKeys)
                        {
                            keyStates.Release(key);
                        }
                        pressedKeys.Clear();
                        continue;
                    }

                    var separator = line.IndexOf(' ');
                    if (separator <= 0 || separator == line.Length - 1
                        || !KeyCodes.TryGetVirtualKey(line[(separator + 1)..], out var virtualKey))
                    {
                        continue;
                    }

                    var action = line[..separator];
                    if (action == "down")
                    {
                        if (pressedKeys.Add(virtualKey))
                        {
                            keyStates.Press(virtualKey);
                        }
                    }
                    else if (action == "up" && pressedKeys.Remove(virtualKey))
                    {
                        keyStates.Release(virtualKey);
                    }
                }
            }
            catch (IOException)
            {
            }
            catch (SocketException)
            {
            }
            catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
            {
            }
            finally
            {
                foreach (var key in pressedKeys)
                {
                    try
                    {
                        keyStates.Release(key);
                    }
                    catch (InvalidOperationException)
                    {
                    }
                }
            }
        }
    }
}

internal sealed class ConnectionWindow : IDisposable
{
    private const uint WsOverlapped = 0x00000000;
    private const uint WsVisible = 0x10000000;
    private const uint WsChild = 0x40000000;
    private const uint WsCaption = 0x00C00000;
    private const uint WsSysMenu = 0x00080000;
    private const uint WsMinimizeBox = 0x00020000;
    private const uint WsTabStop = 0x00010000;
    private const uint WsGroup = 0x00020000;
    private const uint WsExClientEdge = 0x00000200;
    private const uint BsPushButton = 0x00000000;
    private const uint SsLeft = 0x00000000;
    private const uint SsCenter = 0x00000001;
    private const uint WmCreate = 0x0001;
    private const uint WmDestroy = 0x0002;
    private const uint WmClose = 0x0010;
    private const uint WmCommand = 0x0111;
    private const uint WmTimer = 0x0113;
    private const uint WmDeviceChange = 0x0219;
    private const uint WmApp = 0x8000;
    private const nuint DeviceNodesChanged = 0x0007;
    private const nuint TimerId = 1;
    private const int WindowWidth = 540;
    private const int WindowHeight = 340;
    private const uint CheckButtonId = 101;
    private const uint HelpButtonId = 102;

    private static readonly ConcurrentQueue<string> PendingStatuses = new();
    private static readonly WindowProcedure WindowProc = HandleMessage;
    private static nint _windowHandle;
    private static string _statusText = "スマートフォンをUSBで接続してください。";
    private static string _adbPath = string.Empty;
    private static int _checkingDevice;
    private static bool _portForwarded;

    public ConnectionWindow()
    {
        _adbPath = Path.Combine(AppContext.BaseDirectory, "platform-tools", "adb.exe");
        if (!File.Exists(_adbPath))
        {
            _adbPath = Path.Combine(AppContext.BaseDirectory, "adb.exe");
        }
    }

    public void Run()
    {
        var instance = GetModuleHandleW(null);
        var windowClass = new WindowClass
        {
            WindowProcedure = Marshal.GetFunctionPointerForDelegate(WindowProc),
            Instance = instance,
            Cursor = LoadCursorW(0, 32512),
            Background = (nint)6,
            ClassName = "BemaniRemoteConnectionWindow"
        };

        if (RegisterClassW(ref windowClass) == 0)
        {
            ShowError("接続画面を起動できませんでした。");
            return;
        }

        var window = CreateWindowExW(
            0,
            windowClass.ClassName,
            "BEAT KEY - USB 接続",
            WsOverlapped | WsCaption | WsSysMenu | WsMinimizeBox | WsVisible,
            int.MinValue,
            int.MinValue,
            WindowWidth,
            WindowHeight,
            0,
            0,
            instance,
            0);

        if (window == 0)
        {
            ShowError("接続画面を作成できませんでした。");
            return;
        }

        _windowHandle = window;
        CenterWindow(window);
        var message = new NativeMessage();
        while (GetMessageW(ref message, 0, 0, 0) > 0)
        {
            TranslateMessage(ref message);
            DispatchMessageW(ref message);
        }
    }

    public void Dispose() { }

    private static nint HandleMessage(nint window, uint message, nuint wParam, nint lParam)
    {
        switch (message)
        {
            case WmCreate:
                CreateControls(window);
                SetTimer(window, TimerId, 3000, 0);
                return 0;
            case WmDeviceChange when wParam == DeviceNodesChanged:
                _ = CheckUsbDeviceAsync();
                return 0;
            case WmTimer:
                while (PendingStatuses.TryDequeue(out var status))
                {
                    _statusText = status;
                }
                SetWindowTextW(GetDlgItem(window, 103), _statusText);
                _ = CheckUsbDeviceAsync();
                return 0;
            case WmCommand:
                var commandId = (uint)(wParam & 0xFFFF);
                if (commandId == CheckButtonId)
                {
                    _ = CheckUsbDeviceAsync();
                }
                else if (commandId == HelpButtonId)
                {
                    ShellExecuteW(window, "open", "https://developer.android.com/studio/debug/dev-options", null, null, 1);
                }
                return 0;
            case WmClose:
                DestroyWindow(window);
                return 0;
            case WmDestroy:
                KillTimer(window, TimerId);
                PostQuitMessage(0);
                return 0;
            default:
                if (message == WmApp + 1)
                {
                    while (PendingStatuses.TryDequeue(out var status))
                    {
                        _statusText = status;
                    }
                    SetWindowTextW(GetDlgItem(window, 103), _statusText);
                    return 0;
                }
                return DefWindowProcW(window, message, wParam, lParam);
        }
    }

    private static void CreateControls(nint window)
    {
        CreateChild(window, "STATIC", "BEAT KEY", 24, 18, 480, 32, 110, WsChild | WsVisible | SsLeft);
        CreateChild(window, "STATIC", "1. AndroidでUSBデバッグを有効にして、スマートフォンをUSB接続します。", 24, 66, 480, 25, 100, WsChild | WsVisible | SsLeft);
        CreateChild(window, "STATIC", "2. スマートフォンに許可画面が出たら「許可」を選んでください。", 24, 98, 480, 25, 100, WsChild | WsVisible | SsLeft);
        CreateChild(window, "STATIC", "3. Androidアプリを開くと自動で接続します。この画面は開いたままにします。", 24, 130, 480, 25, 100, WsChild | WsVisible | SsLeft);
        CreateChild(window, "STATIC", _statusText, 24, 170, 480, 46, 103, WsChild | WsVisible | SsLeft);
        CreateChild(window, "BUTTON", "接続を確認", 24, 228, 172, 36, CheckButtonId, WsChild | WsVisible | WsTabStop | BsPushButton);
        CreateChild(window, "BUTTON", "USBデバッグの設定方法", 208, 228, 220, 36, HelpButtonId, WsChild | WsVisible | WsTabStop | BsPushButton);
        CreateChild(window, "STATIC", "USB接続を解除するとキーの押下状態も解除されます。", 24, 278, 480, 22, 100, WsChild | WsVisible | SsLeft);
    }

    private static nint CreateChild(nint parent, string className, string title, int x, int y, int width, int height, uint id, uint style)
    {
        return CreateWindowExW(
            id == 103 ? WsExClientEdge : 0,
            className,
            title,
            style,
            x,
            y,
            width,
            height,
            parent,
            (nint)id,
            GetModuleHandleW(null),
            0);
    }

    private static async Task CheckUsbDeviceAsync()
    {
        if (Interlocked.Exchange(ref _checkingDevice, 1) != 0) return;
        try
        {
            if (!File.Exists(_adbPath))
            {
                PostStatus("ADBが見つかりません。配布フォルダー内のplatform-toolsを確認してください。");
                return;
            }

            var devices = await RunAdbAsync("devices");
            if (devices.ExitCode != 0)
            {
                PostStatus($"ADBを起動できませんでした: {devices.Error.Trim()}");
                return;
            }

            if (devices.Output.Contains("\tunauthorized", StringComparison.Ordinal))
            {
                _portForwarded = false;
                PostStatus("スマートフォンに表示されたUSBデバッグの許可をタップしてください。");
                return;
            }

            if (!devices.Output.Split('\n').Any(line => line.TrimEnd('\r').EndsWith("\tdevice", StringComparison.Ordinal)))
            {
                _portForwarded = false;
                PostStatus("スマートフォン未接続です。USB接続とUSBデバッグを確認してください。");
                return;
            }

            if (_portForwarded)
            {
                PostStatus("USB接続済みです。Androidアプリを開いてください。");
                return;
            }

            var reverse = await RunAdbAsync("-d reverse tcp:27272 tcp:27272");
            if (reverse.ExitCode == 0)
            {
                _portForwarded = true;
                PostStatus("USB接続済みです。Androidアプリを開いてください。");
            }
            else
            {
                _portForwarded = false;
                var details = string.Join(" ", reverse.Error, reverse.Output).Trim();
                PostStatus($"ポート転送を設定できませんでした: {details}");
            }
        }
        catch (Exception exception)
        {
            PostStatus($"USB接続を確認できませんでした: {exception.Message}");
        }
        finally
        {
            Volatile.Write(ref _checkingDevice, 0);
        }
    }

    private static async Task<(int ExitCode, string Output, string Error)> RunAdbAsync(string arguments)
    {
        using var process = new Process
        {
            StartInfo = new ProcessStartInfo
            {
                FileName = _adbPath,
                Arguments = arguments,
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                StandardOutputEncoding = Encoding.UTF8,
                StandardErrorEncoding = Encoding.UTF8,
                WorkingDirectory = Path.GetDirectoryName(_adbPath)!
            }
        };

        process.Start();
        var outputTask = process.StandardOutput.ReadToEndAsync();
        var errorTask = process.StandardError.ReadToEndAsync();
        using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(5));
        try
        {
            await process.WaitForExitAsync(timeout.Token);
        }
        catch (OperationCanceledException)
        {
            process.Kill(entireProcessTree: true);
            return (-1, await outputTask, "ADBの応答がタイムアウトしました。");
        }

        return (process.ExitCode, await outputTask, await errorTask);
    }

    private static void PostStatus(string status)
    {
        PendingStatuses.Enqueue(status);
        PostMessageW(_windowHandle, WmApp + 1, 0, 0);
    }

    private static void CenterWindow(nint window)
    {
        if (!GetWindowRect(window, out var rectangle)) return;
        var width = rectangle.Right - rectangle.Left;
        var height = rectangle.Bottom - rectangle.Top;
        var screenWidth = GetSystemMetrics(0);
        var screenHeight = GetSystemMetrics(1);
        SetWindowPos(window, 0, (screenWidth - width) / 2, (screenHeight - height) / 2, 0, 0, 0x0001 | 0x0004);
    }

    private static void ShowError(string message)
    {
        MessageBoxW(0, message, "BEAT KEY", 0x10);
    }

    [UnmanagedFunctionPointer(CallingConvention.Winapi)]
    private delegate nint WindowProcedure(nint window, uint message, nuint wParam, nint lParam);

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    private struct WindowClass
    {
        public uint Style;
        public nint WindowProcedure;
        public int ClassExtra;
        public int WindowExtra;
        public nint Instance;
        public nint Icon;
        public nint Cursor;
        public nint Background;
        public string? MenuName;
        public string ClassName;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct NativeMessage
    {
        public nint Window;
        public uint Message;
        public nuint WParam;
        public nint LParam;
        public uint Time;
        public int PointX;
        public int PointY;
        public uint Private;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct NativeRect
    {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
    private static extern nint GetModuleHandleW(string? moduleName);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern ushort RegisterClassW(ref WindowClass windowClass);

    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern nint CreateWindowExW(uint extendedStyle, string className, string windowName, uint style,
        int x, int y, int width, int height, nint parent, nint menu, nint instance, nint parameter);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern nint DefWindowProcW(nint window, uint message, nuint wParam, nint lParam);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern bool SetWindowTextW(nint window, string text);

    [DllImport("user32.dll")]
    private static extern nint GetDlgItem(nint window, int id);

    [DllImport("user32.dll")]
    private static extern int GetMessageW(ref NativeMessage message, nint window, uint minimum, uint maximum);

    [DllImport("user32.dll")]
    private static extern bool TranslateMessage(ref NativeMessage message);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern nint DispatchMessageW(ref NativeMessage message);

    [DllImport("user32.dll")]
    private static extern nint LoadCursorW(nint instance, nint cursor);

    [DllImport("user32.dll")]
    private static extern nuint SetTimer(nint window, nuint timerId, uint milliseconds, nint timerCallback);

    [DllImport("user32.dll")]
    private static extern bool KillTimer(nint window, nuint timerId);

    [DllImport("user32.dll")]
    private static extern bool DestroyWindow(nint window);

    [DllImport("user32.dll")]
    private static extern void PostQuitMessage(int exitCode);

    [DllImport("user32.dll")]
    private static extern bool PostMessageW(nint window, uint message, nuint wParam, nint lParam);

    [DllImport("user32.dll")]
    private static extern nint GetForegroundWindow();

    [DllImport("user32.dll")]
    private static extern bool GetWindowRect(nint window, out NativeRect rectangle);

    [DllImport("user32.dll")]
    private static extern bool SetWindowPos(nint window, nint insertAfter, int x, int y, int width, int height, uint flags);

    [DllImport("user32.dll")]
    private static extern int GetSystemMetrics(int index);

    [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
    private static extern nint ShellExecuteW(nint window, string operation, string file, string? parameters, string? directory, int showCommand);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int MessageBoxW(nint window, string text, string caption, uint type);
}
