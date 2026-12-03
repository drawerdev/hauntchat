# HauntChat

Apps for old Android phones.

HauntChat brings old Android phones back as AI chat clients. One APK runs on Android 2.3 (API 9)
through Android 17. It is written in plain Java with the standard Android View toolkit
and no external libraries, so it also runs on phones with a 24–32 MB heap.

- No ads, no tracking. The app only connects to the AI provider you choose, and to your own relay
  on the home LAN if you use one.
- Text chat with Google Gemini, OpenRouter, OpenAI-compatible endpoints (you set the URL), OpenAI,
  Anthropic Claude and Ollama on your LAN.
- These are outside services. You bring your own API key, and paid providers bill you directly.
- Export and import of chat history (JSON, Markdown). API keys are never exported.
- English and Japanese.

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="180" alt="Screenshot 1"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="180" alt="Screenshot 2"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="180" alt="Screenshot 3"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="180" alt="Screenshot 4">

## Download

Get it from <https://drawerdev.github.io/> or this repository's Releases.
Each release lists the APK's SHA-256 and the signing certificate's SHA-256 fingerprint.
Copies from anywhere else may be fake.

On Android 2.x–4.x, download the APK on a PC or another phone, then copy it to the device.

## Designed for

| | |
|---|---|
| minSdk | 9 (Android 2.3) |
| targetSdk | 36 (Android 16) |

Old Android versions cannot handle the TLS that today's AI APIs require, so they connect through
the companion relay (`companion-proxy/`, Python 3 standard library only) running on a PC in the
same LAN:

| Android | Relay |
|---|---|
| 2.3–4.0 (API 9–15) | **Required** |
| 4.1–4.4 (API 16–20) | Used by default (you can switch to direct in Settings) |
| 5.0 and later (API 21+) | Not needed (direct) |

See [companion-proxy/README.md](companion-proxy/README.md) to start the relay.

## Providers and the "Untested" mark

| Provider (API) | Tried by the author |
|---|---|
| Google Gemini | Yes |
| OpenRouter | Yes |
| OpenAI-compatible (your own URL) | Yes |
| OpenAI | Untested |
| Anthropic Claude | Untested |
| Ollama (LAN) | Untested |

**"Untested" means the author has not tried that provider with this app yet.** It is still a
normal choice; a one-time notice appears the first time you pick it. If it does not work, please
report it (see "Report a problem").

## API keys: please read

- On **Android 5.1 and older** there is no hardware-backed key store, so API keys are **only
  obfuscated** on the device. Someone who takes the phone or copies its storage may read them.
- Use a **dedicated key with a spending limit** for this app, on any device.
- On old phones, prefer the relay's **delegated-auth mode**, which keeps the key on the PC and
  out of the phone. See the delegated-auth section (in Japanese) of [companion-proxy/README.md](companion-proxy/README.md).
- **The phone-to-relay link is plain HTTP.** Use it only inside your home LAN and never expose the
  relay to the internet.

## Permissions

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | To send your messages to the AI provider you chose (or to your relay) and receive the replies. |
| `android.permission.WRITE_EXTERNAL_STORAGE` (Android 4.3 and older only) | To save exported chat history to the Downloads folder. Not requested on Android 4.4 and later. |

## Tested by the author

| Device | Android | How | What was checked | Date |
|---|---|---|---|---|
| Emulator | 2.3.7 | emulator | Install, launch and the screens (English and Japanese, dark and light themes). Through the relay on a PC: the relay test (`/health`), fetching the model list, and a streamed reply from a local test server that stands in for an OpenAI-compatible API (no real AI provider and no API key were used). Error messages for a server error and for a relay that is not running. "Copy error report". The "Untested" mark and its one-time notice. | 2026-11 |
| Pixel 6 | 17 | real phone | Install of the release APK and direct connections (no relay). A chat round-trip with real API keys on Google Gemini (Gemma 4 26B) and an OpenAI-compatible service. Screen insets (top controls clear the status bar, bottom input sits above the gesture bar). Settings screen (dialog stays visible with the keyboard open, auto-save). "AI-made chat titles" with Google Gemini (`gemini-3.5-flash-lite`) and the OpenAI-compatible service. | 2026-12 |

More real phones will be added here after the author checks them.
Not checked on a real phone yet: anything on Android 2.x. Android 3.x has not been checked at all.

## Reports from users

| Device | Android | Result | Report | Date |
|---|---|---|---|---|
| — | — | — | — | — |

Does it work on your phone? Tell us with the "Device report" issue form, or the form at <https://drawerdev.github.io/>.

## Build

Requirements: JDK 17 or later and the Android SDK with platform 36 (set `sdk.dir` in
`local.properties` or the `ANDROID_HOME` environment variable).

```sh
./gradlew assembleDebug
./gradlew test
./gradlew lint
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
`lint` stops when an API newer than minSdk is used without a `compat/ApiNN…` wrapper.

Release signing reads `HAUNTCHAT_KEYSTORE`, `HAUNTCHAT_KEYSTORE_PASSWORD`, `HAUNTCHAT_KEY_ALIAS`
and `HAUNTCHAT_KEY_PASSWORD` from `~/.gradle/gradle.properties` or the environment. Without them,
`./gradlew assembleRelease` still succeeds and leaves the release APK unsigned; it never falls back
to the debug key.

The relay's tests: `python companion-proxy/test_proxy.py`.

## Report a problem

Tap "Copy error report" under a failed reply (or in Settings → About), then open an issue at
<https://github.com/drawerdev/hauntchat/issues> and paste it.
The report contains only the app version, Android version, device model, provider, model name,
connection mode (direct or relay), HTTP status and the error text. **It never contains API keys,
relay tokens, the endpoint URL's path or your conversations.**

The issues page opens once the repository is public; until then it returns 404.

## License

GPL-3.0-or-later, including the relay (`companion-proxy/`). See [LICENSE](LICENSE) and
[NOTICE](NOTICE) (bundled CA certificates and other notices).

AI is used in development.

## Other apps by drawerdev

- Mataoto — a music player and home screen (Android 5.0 and later)
- Mataoto Lite — a lighter version of Mataoto (Android 2.1 and later)
- Kurakagi — offline two-step verification codes (Android 2.1 and later)

See <https://drawerdev.github.io/> for the full list.

## Support

If you like the app, you can support drawerdev on OFUSE or GitHub Sponsors. The links are on <https://drawerdev.github.io/>.

---

# HauntChat（日本語）

古い Android のためのアプリを作っています。

古い Android 端末を、AI チャットの道具としてもう一度使えるようにするアプリです。
Android 2.3（API 9）から Android 17 まで、1 本の APK で動きます。
外部のライブラリを使わず、Java と Android の標準の部品だけで書いているので、ヒープ 24〜32MB の端末でも動きます。

- 広告・追跡なし。通信するのは、選んだ AI の会社と、使っていれば家の LAN の中の中継だけです。
- Google Gemini・OpenRouter・OpenAI 互換の API（接続先を自分で指定）・OpenAI・Anthropic Claude・Ollama（家の LAN の中）と、文字で会話できます。
- どれも外のサービスです。API キーは自分で用意します。有料の会社の料金は、その会社から直接請求されます。
- 会話の履歴の書き出しと読み込み（JSON・Markdown）。API キーは書き出しません。
- 英語と日本語。

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="180" alt="Screenshot 1"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="180" alt="Screenshot 2"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="180" alt="Screenshot 3"> <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="180" alt="Screenshot 4">

## 入手

<https://drawerdev.github.io/> か、このリポジトリの Releases から入れてください。
各リリースに、APK の SHA-256 と、署名の証明書の指紋（SHA-256）を載せています。
ほかの場所から入れたものは、偽物の可能性があります。

Android 2.x〜4.x では、PC や別のスマホで APK を保存してから、端末へ送ってください。

## 設計の対象

| | |
|---|---|
| minSdk | 9（Android 2.3） |
| targetSdk | 36（Android 16） |

古い Android は、今の AI の API が求める暗号化通信（TLS 1.2 以降）をうまく扱えません。
そこで、同じ LAN の PC で中継（`companion-proxy/`、Python 3 の標準ライブラリだけ）を動かし、端末はそれを経由してつなぎます。

| Android の版 | 中継 |
|---|---|
| 2.3〜4.0（API 9〜15） | **必須** |
| 4.1〜4.4（API 16〜20） | 既定では中継を使います（設定で直接つなぐこともできます） |
| 5.0 以降（API 21〜） | 不要（直接つなぎます） |

中継の始め方は [companion-proxy/README.md](companion-proxy/README.md) を見てください。

## つなげる会社と「未確認」の印

| 会社（API） | 作者の確認 |
|---|---|
| Google Gemini | 確認済み |
| OpenRouter | 確認済み |
| OpenAI 互換（接続先を自分で指定） | 確認済み |
| OpenAI | 未確認 |
| Anthropic Claude | 未確認 |
| Ollama（LAN） | 未確認 |

**「未確認」は、作者がまだこのアプリでその会社を試していない、という意味です。**
使えないようにしているわけではなく、普通に選べます。初めて選んだときに一度だけ案内が出ます。
動かなかったら、下の「問題の報告」の方法で教えてください。

## API キーの扱いについての注意

- **Android 5.1 以前**の端末では、端末の中に安全な鍵の保管場所（Android Keystore）がないため、API キーは**難読化して保存するだけ**です。端末を取られたり中身を抜かれたりすると、キーが読まれるおそれがあります。
- そのため、どの端末でも**使用額の上限を付けた、このアプリ専用のキー**を使ってください。
- 古い端末では、**キーを PC 側の中継に置く「代理認証モード」**をお勧めします。こうすると端末にはキーを入れずに済みます。設定は [companion-proxy/README.md](companion-proxy/README.md) の「代理認証モードの設定」にあります。
- **中継と端末の間は暗号化されない HTTP です。** 家の LAN の中だけで使い、中継をインターネットに公開しないでください。

## 権限

| 権限 | 使う理由 |
|---|---|
| `android.permission.INTERNET` | 選んだ AI の会社（か中継）へメッセージを送り、返事を受け取るため。 |
| `android.permission.WRITE_EXTERNAL_STORAGE`（Android 4.3 以前だけ） | 書き出した会話の履歴を「Download」フォルダに保存するため。Android 4.4 以降では求めません。 |

## 作者が確かめた範囲

| 機種 | Android | 確かめ方 | 何を確かめたか | 日付 |
|---|---|---|---|---|
| エミュレーター | 2.3.7 | エミュレーター | 入れる、起動、画面（日本語と英語、暗い表示と明るい表示）。PC の中継を通して: 中継の接続テスト（`/health`）、モデルの一覧の取得、OpenAI 互換の API の代わりに手元で立てた試験用のサーバーからの返事（少しずつ表示）。本物の AI の会社と API キーは使っていません。サーバーのエラーと、中継が動いていないときの知らせ。「エラー報告をコピー」。「未確認」の印と、最初に一度だけ出る知らせ | 2026-11 |
| Pixel 6 | 17 | 実機 | リリース版の APK を入れ、直接の接続（中継なし）で確認。本物の API キーでの 1 往復の会話: Google Gemini（Gemma 4 26B）と OpenAI 互換のサービス。画面の収まり（上の部品がステータスバーに隠れず、下の入力欄がジェスチャーの線の上に収まる）。設定の画面（キーボードが出てもダイアログが隠れない、自動保存）。「AI で会話の題を作る」（Google Gemini の `gemini-3.5-flash-lite` と OpenAI 互換のサービス） | 2026-12 |

ほかの実機も、作者が確かめてからここに足します。
実機ではまだ確かめていないもの: Android 2.x のすべて。Android 3.x は、まったく確かめていません。

## 利用者の報告

| 機種 | Android | 結果 | 報告 | 日付 |
|---|---|---|---|---|
| — | — | — | — | — |

お使いの端末で動きましたか？ Issue の「動作の報告」か、<https://drawerdev.github.io/> のフォームで知らせてください。

## ビルド

必要なもの: JDK 17 以降と、プラットフォーム 36 の入った Android SDK（`local.properties` の `sdk.dir` か、環境変数 `ANDROID_HOME` で場所を指定）。

```sh
./gradlew assembleDebug
./gradlew test
./gradlew lint
```

APK は `app/build/outputs/apk/debug/app-debug.apk` にできます。
`lint` は、minSdk より新しい API を `compat/ApiNN…` の形を通さずに使うと止まります。

リリース版の署名は、`~/.gradle/gradle.properties` か環境変数の `HAUNTCHAT_KEYSTORE`・`HAUNTCHAT_KEYSTORE_PASSWORD`・`HAUNTCHAT_KEY_ALIAS`・`HAUNTCHAT_KEY_PASSWORD` を読みます。
設定がないときも `./gradlew assembleRelease` は成功し、**署名していない** APK ができます。デバッグ用の鍵で代わりに署名することはありません。

中継のテスト: `python companion-proxy/test_proxy.py`。

## 問題の報告

失敗した返事の下（か、設定 → 情報）の「エラー報告をコピー」を押してから、
<https://github.com/drawerdev/hauntchat/issues> に新しい issue を作って貼り付けてください。
コピーされるのは、アプリの版、Android の版、機種、会社、モデル名、接続のしかた（直接か中継か）、HTTP の状態コード、エラーの文面だけです。**API キー、中継のトークン、接続先 URL のパス、会話の内容は入りません。**

issues のページは、リポジトリを公開するまで 404 になります。

## ライセンス

GPL-3.0-or-later。中継（`companion-proxy/`）も同じです。[LICENSE](LICENSE) と [NOTICE](NOTICE)（同梱している CA 証明書などの表記）を見てください。

開発に AI を使っています。

## drawerdev のほかのアプリ

- Mataoto — 音楽プレイヤー兼ホーム（Android 5.0 以上）
- Mataoto Lite — Mataoto の軽量版（Android 2.1 以上）
- Kurakagi — オフラインの 2 段階認証（Android 2.1 以上）

一覧は <https://drawerdev.github.io/> にあります。

## 応援

気に入ったら、OFUSE や GitHub Sponsors で drawerdev を応援できます。案内は <https://drawerdev.github.io/> にあります。
