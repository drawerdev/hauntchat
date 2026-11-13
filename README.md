# HauntChat

古い Android 端末を、今の AI チャットの道具としてもう一度使えるようにするアプリです。
Android 2.3 から Android 16 まで、**1 本の APK** で動きます。

Google Gemini・OpenRouter・OpenAI 互換の API（自分で接続先を指定するもの）・OpenAI・Anthropic Claude・Ollama（家の LAN の中）につないで、文字で会話できます。
外部のライブラリを使わず、Java と Android の標準の部品だけで書いています。

- パッケージ名: `io.github.drawerdev.aichat`
- 公開場所: https://github.com/drawerdev/hauntchat

---

## 対応範囲

| 項目 | 内容 |
| :--- | :--- |
| 最低の版（`minSdk`） | API 9（Android 2.3） |
| 目標の版（`targetSdk`） | API 36（Android 16） |
| 想定するメモリ | ヒープ 24〜32MB の端末でも動くように作っています |

### 動作確認済みの端末

実機で確かめたものを、ここに書き足していきます。

| 機種 | Android の版 | 確かめた日 | 確かめた会社（API） |
| :--- | :--- | :--- | :--- |
|  |  |  |  |

---

## つなげる会社と「未確認」の印

| 会社（API） | 作者の確認 |
| :--- | :--- |
| Google Gemini | 確認する予定 |
| OpenRouter | 確認する予定 |
| OpenAI 互換（接続先を自分で指定） | 確認する予定 |
| OpenAI | 未確認 |
| Anthropic Claude | 未確認 |
| Ollama（LAN） | 未確認 |

**「未確認」は、作者がまだこのアプリでその会社を試していない、という意味です。**
使えないようにしているわけではなく、普通に選べます。
初めて選んだときに一度だけ案内が出ます。動かなかったら、下の「不具合の報告」の方法で教えてください。

---

## 中継（companion-proxy）が要る範囲

古い Android は、今の AI の API が求める暗号化通信（TLS 1.2 以降）をうまく扱えません。
そこで、家の PC などで中継（`companion-proxy`）を動かし、端末はそれを経由してつなぎます。

| Android の版 | 中継 |
| :--- | :--- |
| 2.3〜4.0（API 9〜15） | **必須** |
| 4.1〜4.4（API 16〜20） | 既定では中継を使います（設定で直接つなぐこともできます） |
| 5.0 以降（API 21〜） | 不要（直接つなぎます） |

中継の始め方は [companion-proxy/README.md](companion-proxy/README.md) を見てください。
動かすのに要るのは Python 3 だけです。

---

## API キーの扱いについての注意

- **Android 5.1 以前**の端末では、端末の中に安全な鍵の保管場所（Android Keystore）がないため、API キーは**難読化して保存するだけ**です。端末を取られたり中身を抜かれたりすると、キーが読まれるおそれがあります。
- そのため、どの端末でも**使用額の上限を付けた、このアプリ専用のキー**を使ってください。
- 古い端末では、**キーを PC 側の中継に置く「代理認証モード」**をお勧めします。こうすると端末にはキーを入れずに済みます。設定は [companion-proxy/README.md](companion-proxy/README.md) の「代理認証モードの設定」にあります。
- **中継と端末の間は暗号化されない HTTP です。** 家の LAN の中だけで使い、中継をインターネットに公開しないでください。

---

## 不具合の報告

1. 返事がエラーになったら、エラーの下にある「**エラー報告用の情報をコピー**」を押します。
   コピーされるのは、アプリの版、Android の版、機種、会社、モデル名、接続のしかた（直接か中継か）、HTTP の状態コード、エラーの文面だけです。**API キー、中継のトークン、接続先 URL の中身、会話の内容は入りません。**
2. 「**報告する**」を押すか、[Issues](https://github.com/drawerdev/hauntchat/issues) を開いて、コピーした内容を貼り付けてください。

---

## ビルドのしかた

必要なもの: JDK 17 以降、Android SDK（API 36 のプラットフォームと build-tools）

```bash
./gradlew assembleDebug          # デバッグ版
./gradlew testDebugUnitTest      # 単体テスト
./gradlew assembleRelease        # リリース版
```

できた APK は `app/build/outputs/apk/` に出ます。

リリース版の署名に使う鍵とパスワードは、リポジトリの外に置きます。
`~/.gradle/gradle.properties` か環境変数に、次の 4 つを設定してください。

```properties
HAUNTCHAT_KEYSTORE=C:\\Users\\<user>\\keys\\hauntchat.keystore
HAUNTCHAT_KEYSTORE_PASSWORD=...
HAUNTCHAT_KEY_ALIAS=hauntchat
HAUNTCHAT_KEY_PASSWORD=...
```

設定がないときも `assembleRelease` は成功し、**署名していない** APK（`app-release-unsigned.apk`）ができます。
デバッグ用の鍵で代わりに署名することはありません。

---

## その他

- 開発に AI を使っています。
- ライセンス: [GPL-3.0-or-later](LICENSE)。中継（`companion-proxy/`）も同じです。同梱している証明書などの表記は [NOTICE](NOTICE) にあります。

---

## English

**HauntChat** brings old Android phones back as usable AI chat clients. One APK runs on Android 2.3 (API 9) through Android 16 (API 36).
It talks to Google Gemini, OpenRouter, OpenAI-compatible endpoints, OpenAI, Anthropic Claude and Ollama on your LAN.

- **Untested providers:** providers marked "Untested" have not been tried by the author yet. They still work as normal choices; please report problems.
- **Relay:** Android 2.3–4.0 needs the companion relay on a PC in the same LAN; 4.1–4.4 uses it by default. See [companion-proxy/README.md](companion-proxy/README.md).
- **API keys:** on Android 5.1 and older, keys are only obfuscated on the device. Use a dedicated key with a spending limit, and prefer the relay's delegated-auth mode, which keeps the key on the PC. The phone-to-relay link is plain HTTP: use it only inside your home LAN.
- **Reporting bugs:** tap "Copy error report" under a failed reply (it contains no API keys, tokens, URLs or chat content) and paste it into [Issues](https://github.com/drawerdev/hauntchat/issues).
- **Building:** JDK 17+ and Android SDK 36; `./gradlew assembleDebug`. Release signing reads `HAUNTCHAT_KEYSTORE`, `HAUNTCHAT_KEYSTORE_PASSWORD`, `HAUNTCHAT_KEY_ALIAS` and `HAUNTCHAT_KEY_PASSWORD` from `~/.gradle/gradle.properties` or the environment; without them the release APK is left unsigned.
- AI is used in development.
- License: [GPL-3.0-or-later](LICENSE), including the relay (`companion-proxy/`). Notices for bundled material such as the CA certificates are in [NOTICE](NOTICE).
