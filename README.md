# BEAT KEY Remote

Androidのネイティブアプリから、USB接続されたWindows PCへキー入力を送るbeatmania風コントローラーです。Android側はブラウザーを使わず、Windows側は軽量なTCP受信アプリです。

## GitHub Actionsでビルド

`Actions`から`Build Android and Windows`を実行すると、次の成果物が作成されます。

- `bemani-remote-android`: Android端末にインストールするAPK
- `bemani-remote-windows`: Windows x64向けの単体実行ファイル

mainブランチへのpushとPull Requestでも自動ビルドします。

## 接続と使い方

1. Windows側の`BemaniRemote.Receiver.exe`を起動します。.NETランタイムは不要です。
2. Android端末で開発者向けオプションとUSBデバッグを有効にしてPCに接続し、USBデバッグ許可を承認します。
3. PCでADBポート転送を設定します。

   ```powershell
   adb reverse tcp:27272 tcp:27272
   ```

4. APKをインストールして`BEAT KEY Remote`を起動します。画面上部が「USB 接続中」になれば操作できます。
5. 「配置」を押して編集モードにし、各ボタンをドラッグして移動、2本指でピンチして個別に拡大・縮小します。「配置 完了」でプレイモードに戻ります。
6. 「キー設定」から各ボタンに割り当てるキーを選びます。初期割り当ては`D F J K L`と`Space`です。

横・縦画面それぞれの配置とキー割り当ては端末に保存されます。入力はWindowsで現在前面にあるアプリへ送られるため、ゲームを前面にしてください。

## 動作の軽さと入力遅延

Androidはタッチ入力を固定長キューに渡し、USB通信は専用スレッドで処理します。入力待ちの間はブロックし、一定間隔のポーリングをしません。Windows側も接続・入力イベントを非同期で待ち、キー操作時だけ`SendInput`を呼び出します。

## 手動ビルド

必要なもの: .NET 10 SDK、Android SDK、JDK 17、Gradle 8.9。

```powershell
dotnet publish .\PcReceiver\BemaniRemote.Receiver.csproj -c Release -r win-x64 --self-contained -p:PublishAot=true -p:StripSymbols=true
gradle -p .\AndroidApp assembleDebug
```

ADB転送は`adb reverse --remove tcp:27272`で解除できます。Windows受信アプリはループバックアドレスのみで待ち受けます。
