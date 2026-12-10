# BEAT KEY Remote

Androidのネイティブアプリから、USB接続されたWindows PCへキー入力を送るbeatmania風コントローラーです。

## インストール

GitHub Actionsの`Build Android and Windows`から次をダウンロードします。

- `bemani-remote-android`: スマートフォンにインストールするAPK
- `bemani-remote-windows`: USB接続を自動設定するWindowsアプリとADBのZIP

## 接続手順

1. Windows用ZIPをフォルダーに展開し、`BemaniRemote.Receiver.exe`を起動します。コマンド入力やADBの別途インストールは不要です。
2. Android端末で開発者向けオプションとUSBデバッグを有効にし、USBケーブルでPCへ接続します。
3. 初回接続時は、スマートフォンに出る「USBデバッグを許可しますか？」を承認してください。Windowsの画面に接続状態が表示されます。
4. APKをインストールして`BEAT KEY Remote`を起動します。以後はUSB接続とアプリ起動で自動的に接続します。Windowsアプリは接続中に起動したままにしてください。

「USBデバッグの設定方法」ボタンからAndroid公式の設定手順を確認できます。端末が検出されない場合は、USBデバッグが有効か、USBケーブルがデータ通信に対応しているか確認してください。Windowsで端末のADBドライバーが必要な場合があります。

「配置」を押して編集モードにし、ボタンを個別にドラッグして移動、2本指でピンチして拡大・縮小できます。「キー設定」ではボタンごとのキーを選べます。横・縦画面それぞれの配置とキー割り当ては端末に保存されます。入力先のゲームはWindowsで前面にしてください。

## ビルド

GitHub Actionsはmainブランチへのpush、Pull Request、手動実行でAndroid APKとADB同梱のWindows ZIPをビルドします。手動ビルドには.NET 10 SDK、Android SDK、JDK 17、Gradle 8.9が必要です。
