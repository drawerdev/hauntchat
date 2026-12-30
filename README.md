<p align="center">
  <img src="art/readme/hero.jpg" width="100%" alt="HauntChat, an app for Android 2.3–17. The same AI chat on an old Android phone, a new Android phone and a BlackBerry.">
</p>

<h1 align="center">HauntChat</h1>

<p align="center">
  <strong>AI chat for old and new Android phones. Start free, or bring your own key.</strong><br>
  Gemini, OpenRouter, OpenAI-compatible services and more. Free, no ads, no tracking.
</p>

<p align="center">
  <a href="https://github.com/drawerdev/hauntchat/releases/latest"><img src="art/readme/download.svg" height="64" alt="Download APK. Android 2.3–17, BlackBerry 10, 0.3 MB"></a>
</p>

<p align="center">
  <a href="https://drawerdev.github.io/hauntchat/">Website</a>
  &nbsp;·&nbsp;
  <a href="https://drawerdev.github.io/news/">What's new</a>
  &nbsp;·&nbsp;
  <a href="#日本語"><strong>日本語</strong></a>
</p>

<br>

<img src="art/readme/start-free.jpg" width="50%" align="right" alt="The first screen: Start free with OpenRouter, or Use my own key">

### Start free, with no key to copy

On Android 5.0 and later, sign in to OpenRouter in your browser, and a free model is chosen for you. On older phones, a guide shows how to get a free Gemini key.

Free models have daily limits and may use your input for training. Don't send personal information.

<br clear="both">

<img src="art/readme/old-phones.jpg" width="50%" align="left" alt="An AI chat on an old Android phone and on a BlackBerry">

### For phones the official apps left behind

One 0.3 MB APK for Android 2.3 to 17, and BlackBerry 10. It does not need Google Play.

Gemini connects straight from the phone on every version. [Other services on Android 4.4 and older](#how-it-connects) go through a small relay on your PC.

<br clear="both">

<img src="art/readme/no-middleman.jpg" width="50%" align="right" alt="The start screen of HauntChat">

### Your chats never pass through the developer

The app connects only to the AI you choose, and to your own relay if you use one.

No ads and no tracking. The source code is open.

<br clear="both">

<p align="center"><sub>The screens are the real app, version 0.3.0, captured in emulators at each screen size. "Your AI model" is a placeholder for the model you choose. The text is the start of a real AI reply. The devices are drawn.</sub></p>

---

## English

**Chat with AI on Android 2.3 to 17, with one APK.**

HauntChat is a free, open-source AI chat app for old and new Android phones, including versions that
official AI apps no longer install on. One 0.3 MB APK runs on every Android version from 2.3
(Gingerbread) to 17, and also on BlackBerry 10.

You can start for free, with the free tier of an outside AI service. On Android 5.0 and later, sign in to
OpenRouter in your browser: there is no key
to copy, and a free model is chosen for you. On Android 4.4 and older, and on BlackBerry 10, the first-run
guide shows how to create a free Gemini key on another phone or a PC. The services set the limits, and free
models may use your input for training or to improve their products, so don't send personal information.

If you already have an API key, bring your own key (BYOK) for Google Gemini, OpenRouter, OpenAI,
Anthropic Claude, an OpenAI-compatible service or Ollama on your LAN.
Google Gemini connects straight from the phone on every version, with no PC.
(Version 0.3.0, checked on real phones in December 2026.)

- Chat with Google Gemini, OpenRouter, OpenAI, Anthropic Claude, any OpenAI-compatible service
  (you set the URL), or Ollama on your LAN.
- Replies appear as they are written. You can send images (to models that support them) and text files.
- Small enough for old phones: 0.3 MB, plain Java, no external libraries. It runs even with a 24–32 MB heap.
  It does not need Google Play or Google Play services.
- No ads, no tracking. The app only connects to the AI provider you choose, and to your own relay
  if you use one.
- Passcode lock, dark and light themes, export and import of chat history (API keys are never exported).
  English and Japanese.

### Download

Get it from <https://drawerdev.github.io/hauntchat/> or this repository's Releases.
Each release lists the APK's SHA-256 and the signing certificate's SHA-256 fingerprint.
Copies from anywhere else may be fake.

### Get started

1. Install the APK. On Android 2.x–4.x, download it on a PC or another phone, then copy it to the device.
2. Open HauntChat and follow the first-run guide:
   - **Android 5.0 and later:** tap "Start free with OpenRouter" and sign in with your browser. There is no key
     to copy, and a free model is chosen for you. OpenRouter is an outside service, not part of HauntChat;
     the free tier and its daily limit are OpenRouter's.
   - **Android 4.4 and older, BlackBerry 10:** tap "Start with a free Gemini key". Create the key on another phone
     or a PC, then enter it in HauntChat.
3. Already have an API key? Tap "Use my own key", then choose the service, enter the key and pick a model in Settings.
   Paid services bill you directly.

Free models may use your input for training. Don't send personal information.

On a phone with very little memory (about 0.5 GB), OpenRouter's sign-up page did not finish in the browser.
If that happens, tap "Trouble with the browser?" to sign in on another device.

### Common questions

#### Do I need an API key to use HauntChat?

You do not have to prepare one on Android 5.0 and later. Sign in to OpenRouter in your browser from the
first-run guide; you need an OpenRouter account. HauntChat then receives a key for your account, so there is
nothing to copy, and picks a free model. On Android 4.4 and older, and on BlackBerry 10, you create a free
Gemini key on another phone or a PC and enter it in HauntChat. If you already have an API key, you can use it.

#### Can I use AI chat on Android 4.4 KitKat, 4.0 or 2.3?

Yes. HauntChat is made for these versions. Google Gemini connects directly from the phone.
OpenAI, Anthropic Claude and OpenRouter refuse connections from Android 4.4 and older, so on those
versions they go through a small relay that you run on a PC at home ([How it connects](#how-it-connects)).

#### The official AI apps do not install on my Android 5–9 phone, or it has no Google Play. Can I use AI chat?

Yes. As of December 2026, the official apps need Google Play and Android 7.0 or later (ChatGPT),
8.0 or later (Claude) or 10 or later (Gemini). HauntChat needs neither: it does not use Google Play
services, and on Android 5.0 and later it connects to every service directly, with no PC.
The author has not tried OpenAI, Claude and Ollama with the app yet
([the "Untested" mark](#providers-and-the-untested-mark)).

#### The official Gemini app does not install on my phone. Can I still use Gemini?

Yes. HauntChat connects to the Gemini API with your own API key from Google AI Studio, so it needs
neither the Gemini app nor Google Play.

#### Can I use ChatGPT or Claude on an old phone?

Not the ChatGPT or Claude apps, but the same companies' models: OpenAI's GPT models and Anthropic's
Claude, with your own API key from OpenAI or Anthropic. API use is billed by that company, separately
from a ChatGPT or Claude subscription. On Android 5.0 and later the app connects directly; on 4.4 and older
it needs the relay. The author has not tried OpenAI and Claude with the app yet
([the "Untested" mark](#providers-and-the-untested-mark)).

#### Do I need a PC?

Not for Google Gemini, on any version. You need a PC on your home network only to use OpenAI,
Anthropic Claude or OpenRouter on Android 4.4 and older. The relay needs only Python 3.

#### Is HauntChat free?

The app is free, with no ads and no in-app purchases. The free AI use is not part of HauntChat: it is the free
tier of an outside service, OpenRouter (Android 5.0 and later) or Google Gemini. That service sets the limit and
can change it, and the free models change too. When you reach the limit, you have to wait until the service lets
you use it again. OpenRouter may offer to sell you credits; you do not need them to start, and HauntChat gets none
of that money. If you use a paid model or a paid API key, that company bills you directly.

#### Is my API key safe?

The key is sent only to the AI service you chose (or to your own relay). The key that HauntChat receives when you
sign in to OpenRouter is stored only on the phone, like a key you enter. On Android 5.1 and older it is
only obfuscated on the phone, and on Android 2.3–4.0 the direct connection uses TLS 1.0. Use a
dedicated key with a spending limit. [Details](#api-keys-please-read)

#### How do I remove the OpenRouter key?

In HauntChat, open Settings, change the API key of OpenRouter to empty and tap Save. That removes it from the phone
only. To stop the key itself, delete it on OpenRouter's website, on the API keys page (openrouter.ai/settings/keys).
Do this if you lose the phone or give it away.

#### Does HauntChat run on BlackBerry 10? Do I need root?

Yes. The same APK runs on BlackBerry 10, and Google Gemini connects directly, with no PC. The app does
not use root: you install the APK from the file manager, and the app carries the root certificates it
needs for Gemini. The one phone the author tested, a BlackBerry Classic with 10.3.3, happens to be
rooted, so a phone without root has not been tried yet. Other models (Passport, Q10, Q5, Z10, Z30, Z3,
Leap) are untested too. If it runs on yours, please tell us. [How to use it](#blackberry-10)

#### Which phones has HauntChat been tested on?

As of December 2026, on real phones: Sony Ericsson Xperia arc (Android 2.3.4), Sony Xperia acro HD
(4.0.4), Vodafone VFD 200 (5.1), Kyocera Qua tab 01 (5.1), Sony Xperia Z5 Compact (7.0), X Compact (8.0) and
XZ2 (15), Google Pixel 6 (17) and BlackBerry Classic (BlackBerry 10.3.3).
Android 3.x (Honeycomb) was checked on an emulator (3.2). [Full table](#tested-by-the-author)

### How it connects

How HauntChat connects depends on the Android version and the AI service:

| Android | Google Gemini | OpenRouter, OpenAI, Anthropic Claude |
|---|---|---|
| 5.0–17 | Direct | Direct |
| 2.3–4.4 | **Direct** | Through a relay on your PC |

Most AI services refuse the older encryption in Android 4.4 and older. The relay solves that: it is a
small program, included here, that you run on a PC in the same LAN. It needs only Python 3.
[How to start the relay](companion-proxy/README.md)

Before you use a direct connection on Android 2.3–4.0, read [the notes on API keys](#api-keys-please-read).

### BlackBerry 10

The same HauntChat APK runs on BlackBerry 10. You can chat with the physical keyboard, and the phone connects
to Google Gemini directly. Other services connect as on Android 2.3–4.4 (see "How it connects").

1. Copy the APK to the phone, open it from the file manager, and allow apps from other sources if asked.
2. In HauntChat, open Settings, enter your API key and pick a model.
3. To type and send without touching the screen, set "Physical keyboard" to **On** in Settings
   ("Auto" does not detect the keyboard on the BlackBerry Classic). Enter adds a line break;
   pressing it again on the empty last line sends.

Tested on one phone only: a BlackBerry Classic (SQC100-1) with BlackBerry 10.3.3. That phone happens
to be rooted and to have extra CA certificates installed, but the app needs neither: it does not use
root, and it carries the root certificates it needs for Google Gemini. A phone without root has not
been tried yet, and other models are untested. Voice input is
not available, and replies cannot be read aloud in Japanese. API keys are only obfuscated on the
phone (see "API keys: please read"). Please tell us how it runs on yours.

### Designed for

HauntChat runs on Android 2.3, 3.x, 4.0, 4.1, 4.2, 4.3, 4.4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16 and 17 (Gingerbread, Honeycomb, Ice Cream Sandwich, Jelly Bean, KitKat, Lollipop and later). One APK.

| | |
|---|---|
| minSdk | 9 (Android 2.3) |
| targetSdk | 36 (Android 16) |

### Permissions

HauntChat asks for no access to your contacts or location.

<details>
<summary>Show each permission and why</summary>

| Permission | Why |
|---|---|
| `android.permission.INTERNET` | To send your messages to the AI provider you chose (or to your relay) and receive the replies. |
| `android.permission.FOREGROUND_SERVICE` | To keep the app running while you sign in to OpenRouter in the browser (Android 5.0–13). It stops when the sign-in ends. |
| `android.permission.WRITE_EXTERNAL_STORAGE` (Android 4.3 and older only) | To save exported chat history to the Downloads folder. Not requested on Android 4.4 and later. |

</details>

### Providers and the "Untested" mark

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

### API keys: please read

- On **Android 5.1 and older** there is no hardware-backed key store, so API keys are **only
  obfuscated** on the device. Someone who takes the phone or copies its storage may read them.
- Use a **dedicated key with a spending limit** for this app, on any device.
- On old phones, prefer the relay's **delegated-auth mode**, which keeps the key on the PC and
  out of the phone. See the delegated-auth section (in Japanese) of [companion-proxy/README.md](companion-proxy/README.md).
- **The phone-to-relay link is plain HTTP.** Use it only inside your home LAN and never expose the
  relay to the internet.
- **On Android 2.3–4.0, the direct connection uses TLS 1.0, which is weak by today's standards**, and
  your API key travels over it. The app still checks the server's certificate. Google may stop
  accepting it at any time. The relay is the safer choice.

### Connection details

What the author found in December 2026 when connecting HauntChat on Android 4.4 and older:

<details>
<summary>Show the details</summary>

- "Auto" uses the relay if you set its URL, and connects directly if not. You can change this in Settings.
- OpenRouter, OpenAI, Anthropic Claude, DeepSeek and Ollama's cloud refused a direct connection from both
  the 2.3.7 and 4.4.2 emulators.
- OpenAI-compatible services differ. Sakura's AI service (api.ai.sakura.ad.jp) accepted the connection
  from the 4.4.2 emulator, but not from 2.3.7; a chat has not been tried.

</details>

### Tested by the author

<details>
<summary>Show the table</summary>

| Device | Android | How | What was checked | Date |
|---|---|---|---|---|
| Sony Ericsson Xperia arc (SO-01C) | 2.3.4 | real phone | Everything, through the relay on a PC; chat with Google Gemini over a direct connection | 2026-12 |
| Sony Xperia acro HD (SO-03D) | 4.0.4 | real phone | Chat with Google Gemini, both through the relay on a PC and over a direct connection, the relay's proxy auth, the screen with the keyboard open, the first-run guide with a Gemini key | 2026-12 |
| BlackBerry Classic (SQC100-1) | BlackBerry 10.3.3 (Android 4.3 runtime) | real phone, rooted | Direct connection: chat with Google Gemini, the model list, typing and sending with the physical keyboard | 2026-12 |
| Vodafone VFD 200 | 5.1 | real phone | Chat (an earlier build of 0.1.0) | 2026-11 |
| Kyocera Qua tab 01 (KYT31) | 5.1 | real tablet | First-run guide: sign-up and sign-in to OpenRouter, chat with a free model | 2026-12 |
| Sony Xperia Z5 Compact (SO-02H) | 7.0 | real phone | First-run guide: sign-in to OpenRouter, chat with a free model | 2026-12 |
| Sony Xperia X Compact (SO-02J) | 8.0 | real phone | First-run guide: sign-in to OpenRouter (no chat) | 2026-12 |
| Sony Xperia XZ2 (SO-03K) | 15 (custom ROM) | real phone | First-run guide: sign-in to OpenRouter | 2026-12 |
| Google Pixel 6 | 17 | real phone | Direct connections: chat with Google Gemini, an OpenAI-compatible service and a free model on OpenRouter, AI-made chat titles, screen insets, the settings screen | 2026-12 |
| Emulator | 2.3.7 | emulator | Through the relay, with a local test server instead of a real AI provider: both languages and themes, error messages, "Copy error report", the "Untested" mark | 2026-11 |
| Emulator (tablet screen) | 3.2 | emulator | Install and start, the main screens, settings, Japanese and the light theme, the chat list; a direct connection to Google Gemini reached Google's server (a fake key was used, so there was no chat) | 2026-12 |
| Emulator | 4.4.2 | emulator | With a local test server instead of a real AI provider: retries, interrupted replies and "Continue", the "Physical keyboard" setting | 2026-12 |

</details>

### Reports from users

| Device | Android | Result | Report | Date |
|---|---|---|---|---|
| — | — | — | — | — |

Does it work on your phone? Tell us with the "Device report" issue form, or the form at <https://drawerdev.github.io/>.

### Build

<details>
<summary>Show how to build</summary>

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

</details>

### Report a problem

Tap "Copy error report" under a failed reply (or in Settings → About), then open an issue at
<https://github.com/drawerdev/hauntchat/issues> and paste it.
The report contains only the app version, Android version, device model, provider, model name,
connection mode (direct or relay), HTTP status, how far the request got, the error type, the seconds it
took and the error text. **It never contains API keys,
relay tokens, the endpoint URL's path or your conversations.**

Found a security problem? Please do not open a public issue. See [SECURITY.md](.github/SECURITY.md).

### License

GPL-3.0-or-later, including the relay (`companion-proxy/`). See [LICENSE](LICENSE) and
[NOTICE](NOTICE) (bundled CA certificates and other notices).

AI is used in development.

### Other apps by drawerdev

- [Mataoto](https://github.com/drawerdev/mataoto) — A music player worth looking at. Turns an old phone into a dedicated player. (Android 5.0–17. For Android 2.1–4.4 or slow phones up to Android 14: [Mataoto Lite](https://github.com/drawerdev/mataotolite))
- [Kurakagi](https://github.com/drawerdev/kurakagi) — An offline two-factor authenticator (TOTP) for old and new Android phones. (Android 2.1–17)
- [HopHutch](https://github.com/drawerdev/hophutch) — iPhone, PC, BlackBerry 10, Windows Phone: connect them all to one Android phone. (Android 2.3–17, BlackBerry 10)
- [TrailPocket](https://github.com/drawerdev/trailpocket) — Offline map, search and walking or cycling routes for old and new Android phones. (Android 4.4–17)

See <https://drawerdev.github.io/> for the full list.

### Support

If you like the app, you can support drawerdev on [OFUSE](https://ofuse.me/drawerdev) (optional, changes nothing in the app).

---

## 日本語

<p>
  <a href="https://github.com/drawerdev/hauntchat/releases/latest"><img src="art/readme/download-ja.svg" height="64" alt="APK を入手。Android 2.3〜17・BlackBerry 10・0.3 MB"></a>
</p>

**古い端末でも、新しい端末でも使える AI チャット。** 無料で始められます。自分のキーも使えます。

[サイト](https://drawerdev.github.io/ja/hauntchat/) · [更新情報](https://drawerdev.github.io/ja/news/)

<br>

<img src="art/readme/start-free.jpg" width="50%" align="right" alt="最初の画面。「OpenRouter で無料で始める」と「自分のキーを使う」が選べる（英語の表示）">

### 無料で始められて、キーを写さなくてよい

Android 5.0 以降は、ブラウザーで OpenRouter にログインするだけです。無料のモデルが自動で選ばれます。もっと古い端末では、Gemini の無料のキーの作り方を案内します。

無料のモデルには 1 日の上限があり、入力を学習に使うことがあります。個人の情報は送らないでください。

<br clear="both">

<img src="art/readme/old-phones.jpg" width="50%" align="left" alt="古い Android と BlackBerry での AI との会話">

### 公式アプリが入らなくなった端末にも

0.3 MB の APK 1 本で、Android 2.3〜17 と BlackBerry 10 に。Google Play は要りません。

Gemini には、どの版でも端末からそのままつながります。[Android 4.4 以前でほかの会社を使うとき](#つなぎ方)は、PC で動かす小さな中継を通します。

<br clear="both">

<img src="art/readme/no-middleman.jpg" width="50%" align="right" alt="HauntChat の起動時の画面">

### 会話は開発者を通らない

つなぐのは、選んだ AI の会社と、使っていれば自分の中継だけです。

広告も追跡もありません。ソースコードを公開しています。

<br clear="both">

<p align="center"><sub>画面は本物のアプリ（版 0.3.0）を、エミュレーターで各画面の大きさにして写したものです。「Your AI model」は、選んだモデルの名前が出る所の仮の名前です。会話の文は、本物の AI の返事の冒頭です。端末は絵です。</sub></p>

**Android 2.3 から 17 まで、1 本の APK で AI とチャットできます。**

HauntChat は、古い端末でも、新しい端末でも使える、無料・オープンソースの AI チャットです。公式の AI アプリが入らなくなった版の Android でも使えます。
0.3MB の 1 本の APK が、Android 2.3（Gingerbread）から 17 までのどの版でも動き、BlackBerry 10 でも動きます。

外部の AI サービスの無料枠を使って、無料で始められます。Android 5.0 以降は、ブラウザーで OpenRouter にログインします。キーを写す必要はなく、無料のモデルが自動で選ばれます。Android 4.4 以前と BlackBerry 10 では、別のスマホか PC で Gemini の無料のキーを作る方法を、最初の案内で示します。
使える回数の上限は、それぞれの会社が決めます。無料のモデルは、入力を学習や製品の改善に使うことがあるので、個人の情報は送らないでください。

API キーを持っているなら、自分のキー（BYOK: Bring Your Own Key）で Google Gemini・OpenRouter・OpenAI・Anthropic Claude・OpenAI 互換のサービス・家の LAN の中の Ollama につなげます。
Google Gemini には、どの版でも端末からそのままつながり、PC は要りません。
（版 0.3.0。2026 年 12 月に実機で確かめた時点）

- Google Gemini・OpenRouter・OpenAI・Anthropic Claude・OpenAI 互換のサービス（接続先を自分で指定）・家の LAN の中の Ollama と会話できます。
- 返事は、書かれるそばから表示されます。画像（対応するモデルだけ）とテキストファイルも送れます。
- 古い端末に収まる小ささ: 0.3MB、Java だけ、外部のライブラリなし。ヒープ 24〜32MB の端末でも動きます。
  Google Play も Google Play 開発者サービスも要りません。
- 広告・追跡なし。通信するのは、選んだ AI の会社と、使っていれば自分の中継だけです。
- パスコードロック、暗い表示と明るい表示、会話の履歴の書き出しと読み込み（API キーは書き出しません）。英語と日本語。

### 入手

<https://drawerdev.github.io/ja/hauntchat/> か、このリポジトリの Releases から入れてください。
各リリースに、APK の SHA-256 と、署名の証明書の指紋（SHA-256）を載せています。
ほかの場所から入れたものは、偽物の可能性があります。

### 始め方

1. APK を入れます。Android 2.x〜4.x では、PC や別のスマホで保存してから、端末へ送ってください。
2. HauntChat を開き、最初の案内のとおりに進めます。
   - **Android 5.0 以降**: 「OpenRouter で無料で始める」を押し、ブラウザーでログインします。キーを写す必要はなく、無料のモデルが自動で選ばれます。OpenRouter は HauntChat とは別の、外部のサービスです。無料枠も 1 日の上限も OpenRouter の物です。
   - **Android 4.4 以前と BlackBerry 10**: 「Gemini の無料キーで始める」を押します。キーは別のスマホか PC で作り、HauntChat に入れます。
3. API キーを持っているなら、「自分のキーを使う」を押し、「設定」で会社を選び、キーを入れて、モデルを選びます。有料の会社の料金は、その会社から直接請求されます。

無料のモデルは、入力を学習に使うことがあります。個人の情報は送らないでください。

メモリーがとても少ない端末（約 0.5 GB）では、OpenRouter の登録のページがブラウザーで最後まで進みませんでした。
そのときは「ブラウザーでうまくいかないとき」を押し、別の機器でログインしてください。

### よくある質問

#### HauntChat を使うのに API キーは要りますか？

Android 5.0 以降では、自分で用意しなくても始められます。最初の案内から、ブラウザーで OpenRouter にログインします（OpenRouter のアカウントが要ります）。HauntChat がそのアカウントのキーを受け取るので写す必要はなく、無料のモデルが自動で選ばれます。
Android 4.4 以前と BlackBerry 10 では、別のスマホか PC で Gemini の無料のキーを作り、HauntChat に入れます。API キーを持っているなら、それを使うこともできます。

#### Android 4.4（KitKat）・4.0・2.3 で AI チャットは使えますか？

使えます。HauntChat はこの版のために作っています。Google Gemini には、端末からそのままつながります。
OpenAI・Anthropic Claude・OpenRouter は Android 4.4 以前からの接続を断るので、この版では家の PC で動かす小さな中継を通します（[つなぎ方](#つなぎ方)）。

#### Android 5〜9 で公式の AI アプリが入らない端末や、Google Play の無い端末でも使えますか？

使えます。2026 年 12 月の時点で、公式のアプリは Google Play と、Android 7.0 以降（ChatGPT）・8.0 以降（Claude）・10 以降（Gemini）が要ります。HauntChat はどちらも要りません。
Google Play 開発者サービスを使わず、Android 5.0 以降ではどの会社にも PC なしでそのままつながります。OpenAI・Claude・Ollama は、作者がまだこのアプリで試していません（[「未確認」の印](#つなげる会社と未確認の印)）。

#### 公式の Gemini のアプリが入らない端末でも、Gemini を使えますか？

使えます。HauntChat は、Google AI Studio で用意した自分の API キーで Gemini の API につなぐので、Gemini のアプリも Google Play も要りません。

#### 古い端末で ChatGPT や Claude は使えますか？

ChatGPT や Claude のアプリではありませんが、同じ会社のモデル（OpenAI の GPT・Anthropic の Claude）を、自分の API キーで使えます。キーは OpenAI か Anthropic で用意します。API の料金は、ChatGPT や Claude の月額とは別に、その会社から請求されます。
Android 5.0 以降はそのまま、4.4 以前は中継を通してつながります。OpenAI と Claude は、作者がまだこのアプリで試していません（[「未確認」の印](#つなげる会社と未確認の印)）。

#### PC は要りますか？

Google Gemini なら、どの版でも要りません。PC が要るのは、Android 4.4 以前で OpenAI・Anthropic Claude・OpenRouter を使うときだけです。中継に要るのは Python 3 だけです。

#### HauntChat は無料ですか？

アプリは無料で、広告もアプリ内の課金もありません。
AI を無料で使える分は、HauntChat のものではなく、外部のサービスの無料枠です（Android 5.0 以降は OpenRouter、4.4 以前と BlackBerry 10 は Google Gemini）。使える回数には上限があります。上限はそのサービスが決め、変わることがあります。無料で使えるモデルも入れ替わります。上限に達したら、また使えるようになるまで待ってください。
OpenRouter でクレジットの購入をすすめる画面が出ることがありますが、買わなくても始められます。そのお金は HauntChat には入りません。有料のモデルや有料の API キーを使う場合は、その会社から直接請求されます。

#### API キーは安全ですか？

キーを送るのは、選んだ AI の会社（と、使っていれば自分の中継）だけです。OpenRouter へのログインで受け取ったキーも、自分で入れたキーと同じく、端末の中だけに保存します。Android 5.1 以前ではキーを難読化して保存するだけで、Android 2.3〜4.0 の直接の接続は TLS 1.0 です。
使用額の上限を付けた、このアプリ専用のキーを使ってください。[詳しく](#api-キーの扱いについての注意)

#### OpenRouter のキーを消すには？

HauntChat の「設定」で、OpenRouter の API キーを空にして「保存」を押します。消えるのは端末の中のキーだけです。キーそのものを使えなくするには、OpenRouter のサイトの API キーのページ（openrouter.ai/settings/keys）で削除してください。端末をなくしたときや人に譲るときは、こちらも行ってください。

#### HauntChat は BlackBerry 10 でも使えますか？ root 化は要りますか？

使えます。同じ APK が BlackBerry 10 で動き、Google Gemini には PC なしでつながります。アプリは root を使いません。APK はファイルマネージャーから入れられ、Gemini につなぐのに要るルート証明書はアプリが持っています。
ただ、作者が試した 1 台（BlackBerry Classic、10.3.3）はたまたま root 化してあったので、root 化していない端末はまだ試していません。ほかの機種（Passport・Q10・Q5・Z10・Z30・Z3・Leap）も未確認です。動いたら、ぜひ知らせてください。[使い方](#blackberry-10-1)

#### HauntChat はどの端末で確かめましたか？

2026 年 12 月の時点で、実機は Sony Ericsson Xperia arc（Android 2.3.4）・Sony Xperia acro HD（4.0.4）・Vodafone VFD 200（5.1）・Kyocera Qua tab 01（5.1）・Sony Xperia Z5 Compact（7.0）・Xperia X Compact（8.0）・Xperia XZ2（15）・Google Pixel 6（17）・BlackBerry Classic（BlackBerry 10.3.3）です。
Android 3.x（Honeycomb）は、エミュレーター（3.2）で確かめました。[表を見る](#作者が確かめた範囲)

### つなぎ方

HauntChat のつなぎ方は、Android の版と AI の会社で次のように変わります。

| Android | Google Gemini | OpenRouter・OpenAI・Anthropic Claude |
|---|---|---|
| 5.0〜17 | そのまま | そのまま |
| 2.3〜4.4 | **そのまま** | PC の中継を使う |

Android 4.4 以前の古い暗号化通信は、多くの AI の会社に断られます。それを助けるのが中継です。
同じ LAN の PC で動かす小さなプログラムで、ここに同梱しています。要るのは Python 3 だけです。
[中継の始め方](companion-proxy/README.md)

Android 2.3〜4.0 で中継なしで使う前に、[API キーの扱いについての注意](#api-キーの扱いについての注意)を読んでください。

### BlackBerry 10

HauntChat の同じ APK が BlackBerry 10 でも動きます。物理キーボードで会話でき、Google Gemini にそのままつながります。
ほかの会社へのつなぎ方は、Android 2.3〜4.4 と同じです（「つなぎ方」を見てください）。

1. APK を端末へ送り、ファイルマネージャーから開きます。ほかの場所から入れるアプリの許可を求められたら、許可します。
2. HauntChat の「設定」を開き、API キーを入れて、モデルを選びます。
3. 画面に触らずに打って送るには、「設定」の「物理キーボード」を**オン**にします（BlackBerry Classic では「自動」だとキーボードを見つけられません）。
   Enter で改行、空の最後の行でもう 1 回押すと送信です。

確かめたのは 1 台だけです: BlackBerry Classic（SQC100-1）、BlackBerry 10.3.3。この端末はたまたま root 化して CA 証明書を足してありますが、アプリにはどちらも要りません。アプリは root を使わず、Google Gemini につなぐのに要るルート証明書を自分で持っています。
root 化していない端末とほかの機種では、まだ確かめていません。音声入力は使えず、日本語の読み上げもできません。
API キーは端末の中で難読化されるだけです（「API キーの扱いについての注意」を見てください）。
お使いの端末で動いたか、ぜひ知らせてください。

### 設計の対象

HauntChat は、Android 2.3、3.x、4.0、4.1、4.2、4.3、4.4、5、6、7、8、9、10、11、12、13、14、15、16、17 で使えるように作っています（APK は 1 本）。

| | |
|---|---|
| minSdk | 9（Android 2.3） |
| targetSdk | 36（Android 16） |

### 権限

連絡先と位置の権限は求めません。

<details>
<summary>権限と理由の表を見る</summary>

| 権限 | 使う理由 |
|---|---|
| `android.permission.INTERNET` | 選んだ AI の会社（か中継）へメッセージを送り、返事を受け取るため。 |
| `android.permission.FOREGROUND_SERVICE` | ブラウザーで OpenRouter にログインしている間、アプリが終わらされないようにするため（Android 5.0〜13）。ログインが終わると止まります。 |
| `android.permission.WRITE_EXTERNAL_STORAGE`（Android 4.3 以前だけ） | 書き出した会話の履歴を「Download」フォルダに保存するため。Android 4.4 以降では求めません。 |

</details>

### つなげる会社と「未確認」の印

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

### API キーの扱いについての注意

- **Android 5.1 以前**の端末では、端末の中に安全な鍵の保管場所（Android Keystore）がないため、API キーは**難読化して保存するだけ**です。端末を取られたり中身を抜かれたりすると、キーが読まれるおそれがあります。
- そのため、どの端末でも**使用額の上限を付けた、このアプリ専用のキー**を使ってください。
- 古い端末では、キーを PC 側の中継に置く**代理認証モード**をお勧めします。こうすると端末にはキーを入れずに済みます。設定は [companion-proxy/README.md](companion-proxy/README.md) の「代理認証モードの設定」にあります。
- **中継と端末の間は暗号化されない HTTP です。** 家の LAN の中だけで使い、中継をインターネットに公開しないでください。
- **Android 2.3〜4.0 の直接の接続は TLS 1.0 で、今の基準では弱い暗号化です。** API キーもこの通信で送られます。接続先の証明書は確かめています。Google が受け付けをやめれば使えなくなります。中継のほうが安全です。

### 接続の詳細

Android 4.4 以前で HauntChat をつないだときの、2026 年 12 月に作者が確かめた結果です。

<details>
<summary>詳しく見る</summary>

- 「自動」は、中継の URL を設定していれば中継、なければ直接つなぎます（設定で変えられます）。
- OpenRouter・OpenAI・Anthropic Claude・DeepSeek・Ollama のクラウドには、2.3.7 と 4.4.2 のエミュレーターのどちらからも、直接の接続を断られました。
- OpenAI 互換のサービスは、会社によって違います。さくらの AI（api.ai.sakura.ad.jp）は、4.4.2 のエミュレーターからの接続は受け付け、2.3.7 からは断りました。会話は試していません。

</details>

### 作者が確かめた範囲

<details>
<summary>表を見る</summary>

| 機種 | Android | 確かめ方 | 何を確かめたか | 日付 |
|---|---|---|---|---|
| Sony Ericsson Xperia arc（SO-01C） | 2.3.4 | 実機 | 一通り（PC の中継を通して）、直接の接続での Google Gemini との会話 | 2026-12 |
| Sony Xperia acro HD（SO-03D） | 4.0.4 | 実機 | Google Gemini での会話（PC の中継を通した接続と、直接の接続）、中継の代理認証、キーボードが出たときの画面、最初の案内から Gemini のキーで会話 | 2026-12 |
| BlackBerry Classic（SQC100-1） | BlackBerry 10.3.3（Android 4.3 のランタイム） | 実機（root 化） | 直接の接続: Google Gemini での会話、モデルの一覧、物理キーボードでの入力と送信 | 2026-12 |
| Vodafone VFD 200 | 5.1 | 実機 | 会話（0.1.0 の前のビルド） | 2026-11 |
| Kyocera Qua tab 01（KYT31） | 5.1 | 実機（タブレット） | 最初の案内: OpenRouter の登録とログイン、無料のモデルでの会話 | 2026-12 |
| Sony Xperia Z5 Compact（SO-02H） | 7.0 | 実機 | 最初の案内: OpenRouter のログイン、無料のモデルでの会話 | 2026-12 |
| Sony Xperia X Compact（SO-02J） | 8.0 | 実機 | 最初の案内: OpenRouter のログイン（会話はしていない） | 2026-12 |
| Sony Xperia XZ2（SO-03K） | 15（カスタム ROM） | 実機 | 最初の案内: OpenRouter のログイン | 2026-12 |
| Google Pixel 6 | 17 | 実機 | 直接の接続: Google Gemini・OpenAI 互換のサービス・OpenRouter の無料のモデルでの会話、AI で会話の題を作る、画面の収まり、設定の画面 | 2026-12 |
| エミュレーター | 2.3.7 | エミュレーター | 中継を通し、本物の AI の会社の代わりに手元の試験用のサーバーで: 日本語と英語・暗い表示と明るい表示、エラーの知らせ、「エラー報告をコピー」、「未確認」の印 | 2026-11 |
| エミュレーター（タブレットの画面） | 3.2 | エミュレーター | 入れる・起動・主な画面・設定・日本語と明るい表示・会話の一覧。直接の接続で Google Gemini のサーバーまで届いた（作り物のキーを使ったので、会話はしていない） | 2026-12 |
| エミュレーター | 4.4.2 | エミュレーター | 本物の AI の会社の代わりに手元の試験用のサーバーで: 送り直し、途中で止まった返事と「続きから」、「物理キーボード」の設定 | 2026-12 |

</details>

### 利用者の報告

| 機種 | Android | 結果 | 報告 | 日付 |
|---|---|---|---|---|
| — | — | — | — | — |

お使いの端末で動きましたか？ Issue の「動作の報告」か、<https://drawerdev.github.io/> のフォームで知らせてください。

### ビルド

<details>
<summary>手順を見る</summary>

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

</details>

### 問題の報告

失敗した返事の下（か、設定 → 情報）の「エラー報告をコピー」を押してから、
<https://github.com/drawerdev/hauntchat/issues> に新しい issue を作って貼り付けてください。
コピーされるのは、アプリの版、Android の版、機種、会社、モデル名、接続のしかた（直接か中継か）、HTTP の状態コード、どの段階で失敗したか、エラーの種類、かかった秒数、エラーの文面だけです。**API キー、中継のトークン、接続先 URL のパス、会話の内容は入りません。**

セキュリティの問題は、公開の issue に書かず、[SECURITY.md](.github/SECURITY.md) の方法で知らせてください。

### ライセンス

GPL-3.0-or-later。中継（`companion-proxy/`）も同じです。[LICENSE](LICENSE) と [NOTICE](NOTICE)（同梱している CA 証明書などの表記）を見てください。

開発に AI を使っています。

### drawerdev のほかのアプリ

- [Mataoto](https://github.com/drawerdev/mataoto) — 眺めて楽しい音楽プレイヤー。古いスマホを音楽専用機に。（Android 5.0〜17。4.4 以前か、動作が重い 14 までの端末は [Mataoto Lite](https://github.com/drawerdev/mataotolite)）
- [Kurakagi](https://github.com/drawerdev/kurakagi) — 通信しない 2 段階認証（TOTP）。古い端末でも、新しい端末でも。（Android 2.1〜17）
- [HopHutch](https://github.com/drawerdev/hophutch) — iPhone も PC も、BlackBerry 10 も Windows Phone も、Android 1 台につながる。（Android 2.3〜17、BlackBerry 10）
- [TrailPocket](https://github.com/drawerdev/trailpocket) — 通信しない地図。検索と、徒歩・自転車の道案内も。（Android 4.4〜17）

一覧は <https://drawerdev.github.io/> にあります。

### 応援

気に入ったら、[OFUSE](https://ofuse.me/drawerdev) で drawerdev を応援できます（任意。アプリの機能は変わりません）。
