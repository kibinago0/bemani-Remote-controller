using System.Net;
using System.Net.Sockets;
using BemaniRemote.Receiver;

const int port = 27272;
using var listener = new TcpListener(IPAddress.Loopback, port);
var keyStates = new KeyStateManager();
var shutdown = new CancellationTokenSource();
var clientTasks = new List<Task>();

Console.CancelKeyPress += (_, eventArgs) =>
{
    eventArgs.Cancel = true;
    shutdown.Cancel();
    listener.Stop();
};

listener.Start();
Console.WriteLine($"Bemani Remote listening on 127.0.0.1:{port}");
Console.WriteLine("Connect an Android phone over USB and run: adb reverse tcp:27272 tcp:27272");

try
{
    while (!shutdown.IsCancellationRequested)
    {
        var client = await listener.AcceptTcpClientAsync(shutdown.Token);
        clientTasks.RemoveAll(task => task.IsCompleted);
        clientTasks.Add(HandleClientAsync(client, keyStates, shutdown.Token));
    }
}
catch (OperationCanceledException) when (shutdown.IsCancellationRequested)
{
}
catch (SocketException) when (shutdown.IsCancellationRequested)
{
}
await Task.WhenAll(clientTasks);

static async Task HandleClientAsync(TcpClient client, KeyStateManager keyStates, CancellationToken serverCancellation)
{
    using (client)
    {
        var pressedKeys = new HashSet<ushort>();
        try
        {
            await using var stream = client.GetStream();
            using var reader = new StreamReader(stream);
            while (await reader.ReadLineAsync(serverCancellation) is { } line)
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
        catch (OperationCanceledException) when (serverCancellation.IsCancellationRequested)
        {
        }
        catch (InvalidOperationException exception)
        {
            Console.Error.WriteLine($"Could not send keyboard input: {exception.Message}");
        }
        finally
        {
            foreach (var key in pressedKeys)
            {
                try
                {
                    keyStates.Release(key);
                }
                catch (InvalidOperationException exception)
                {
                    Console.Error.WriteLine($"Could not release a keyboard key: {exception.Message}");
                }
            }
        }
    }
}
