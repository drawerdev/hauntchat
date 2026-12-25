# モダン UI 搭載・超広互換 AI / LLM チャットクライアント設計仕様書
## プロジェクト名：HauntChat
### 〜 Android 2.3 (API 9: Xperia arc) 〜 Android 16 (API 36) 単一 APK アーキテクチャ 〜

---

## 1. プロジェクト概要・コンセプト

### 1.1 コンセプト
2011 年発売の **Sony Ericsson Xperia arc（Android 2.3 / API 9, RAM 512MB）** のようなレガシー名機から、**2026 年現在の最新端末（Android 15/16, API 35/36）** まで、**たった 1 本の APK** で動作するオープンソース AI チャットクライアントです。

* **デザインの徹底刷新**: 古い Android 特有のパーツや SF 的・過剰な装飾を一切排除し、**2026 年現在の最新 AI チャットアプリ（ChatGPT / Claude / Gemini 公式アプリ等）に準拠した「クリーン・ミニマル・高可読性」の UI** を、Pure Java ＋ 標準描画 API のみで実現します。
* **ハイブリッド通信設計**: OS 世代に応じて **「端末単体の直接接続（API 21+ 本命）」** と **「プロキシ経由／軽量接続（API 9〜19）」** をシームレスに切り替えられます。

### 1.2 動作要件・ビルド基盤
| 項目 | 仕様 |
| :--- | :--- |
| **最低動作環境 (`minSdk`)** | **API 9（Android 2.3 Gingerbread / Xperia arc 出荷状態）** |
| **ターゲット環境 (`targetSdk`)** | **API 35（Android 15）** または **API 36（Android 16）** |
| **開発言語・構成** | **Pure Java（Java 8 言語構文 + D8 言語脱糖のみ）**（※Kotlin / AndroidX / C言語 `.so` 不使用） |
| **Desugaring 制限** | **`coreLibraryDesugaringEnabled = false`**（`desugar_jdk_libs` 不使用。`j$.*` クラス群による DEX 肥大化を防止） |
| **ビルドツール方針** | **AGP 8.x 安定版（推奨）** または AGP 9（Gradle 9.1+ / JDK 17+ 必須、`minSdk = 9` は `build.gradle` 側に記述） |
| **DEX / メモリ制限** | シングル DEX（64K メソッド未満）、Dalvik LinearAlloc 5MB 以内、ヒープ上限 24〜32MB 想定、16KB ページサイズ対応（`.so` 不使用により自動準拠） |
| **APK 署名・整合** | 署名前 **`zipalign -p 4`** 必須、`apksigner` による **v1（SHA-1 互換）＋ v2 ＋ v3** 署名 |
| **対応 API プロバイダ** | Google Gemini, OpenAI, Anthropic Claude, OpenRouter, Ollama (LAN), OpenAI 互換全般 |

---

## 2. 最新 AI チャット準拠 UI 設計（API 9〜36 完全対応）

OS 標準の古い枠線・立体ボタン・タイトルバーを無効化し、現代 AI チャットの王道レイアウトを `GradientDrawable`（API 1〜）と精密な余白・タイポグラフィで構築します。

### 2.1 2026 年風・ミニマルデザイン原則
* **カラーパレット（ダーク / ライト両対応・ニュートラル基調）**:
  - **ダーク基調（標準）**: 背景 `#121214`、サーフェス（入力バー・ユーザー吹き出し）`#202024`、枠線 `#2E2E34`、文字 `#ECECF1`、サブ文字 `#9A9AA4`、ボタン強調 `#FFFFFF`（黒文字）または落ち着いたソフトアクセント。
  - **ライト基調（切替可）**: 背景 `#FFFFFF`、サーフェス `#F4F4F6`、枠線 `#E4E4E9`、文字 `#18181B`、ボタン強調 `#18181B`（白文字）。
  - 派手な光粒パーティクルや原色装飾は使わず、**文字の読みやすさと余白の美しさ** に徹します。
* **「吹き出しの引き算」チャットレイアウト**:
  - **ユーザーの発言**: 右寄せの柔らかい角丸ピル（最大幅 80%、サーフェス色）。
  - **AI の回答**: **枠線や囲いをつけないフルワイド表示**（左端に小さなモデルアイコン、または本文のみをゆったりした行間で表示）。長文やコードの可読性を最大化します。
* **3点構成のミニマル・トップバー**:
  - 左：ハンバーガーメニュー（スレッド履歴ドロワー開閉。会話の画面の横スワイプでも開閉）
  - 中央：**モデル切替ピル**（例：`Gemini 2.5 Flash ▾` — タップで検索付きモデル選択モーダルを表示）
  - 右：新規チャットボタン（紙とペンのアイコン。会話を始める前は薄く、押せない）
  - 設定はドロワーの下の「設定」から開く。ドロワーの下には、横幅いっぱいの「+ 新しい会話」も置く
* **浮遊ピル型コンポーザー（ボトム入力欄）**:
  - 画面下部に角丸 `24dp` の浮遊カプセル型入力エリアを配置。
  - 左に `+` ボタン（画像添付 / テキストファイル添付）、中央に複数行対応テキスト入力、右に円形の「送信（↑）」／「生成停止（■）」ボタン。
* **ウェルカム画面**:
  - 空スレッド時は画面中央にクリーンなアイコンとメッセージ、下部にワンタップで質問を始められる角丸のサジェストカード（プロンプト例）を配置。
* **現代的なコードブロック ＆ 思考プロセス表示**:
  - **コードブロック**: 上部に言語名と `Copy` ボタンが付いた 2 段構造の角丸ダークコンテナ（等幅フォント・横スクロール対応）。
  - **Thinking ブロック**: Gemini / Claude 等の思考プロセスを「思考中... / 思考プロセスを表示 ▾」というシンプルなアコーディオンピルに格納。

### 2.2 世代別 UI 互換テクニック（API 9 〜 36 共存）
API 9 での `VerifyError` を防ぐため、高 API 依存コードは物理ファイルを分離し、**Wrapper クラスの引数・戻り値は `View` / `Context` / プリミティブ等の API 9 既存型のみ** に限定します（R8 インライン化対策）。

* **Android 15/16（API 35/36）Edge-to-Edge・IME・カットアウト対応**:
  - `targetSdk 35` で Edge-to-Edge が強制（36 でオプトアウト廃止）されるため、`adjustResize` のみではキーボード（IME）表示時に入力欄が隠れます。
  - **`Api30InsetsWrapper.java`（API 30+）**: `window.setDecorFitsSystemWindows(false)` を明示呼び出しして Android 11〜14（API 30〜34）と 15/16（API 35/36）の挙動を統一し、`WindowInsets.Type.systemBars() | ime() | displayCutout()` で上下左右パディングを動的調整（`WindowInsets.CONSUMED` 返却により二重パディングを防止）。
  - **`Api20InsetsWrapper.java`（API 20〜29）**: システムの `adjustResize` と競合しないよう `systemWindowInset*` の適用責務を切り分け（または `SYSTEM_UI_FLAG_LAYOUT_*` で統一）して二重余白を防止します。
  - **システムバーアイコン視認性**: ライト/ダークテーマ切替時に、`WindowInsetsController.setSystemBarsAppearance`（API 30+）および `SYSTEM_UI_FLAG_LIGHT_STATUS_BAR`（API 23〜29）を切り替え、白背景に白アイコンとなる不具合を防止します。
* **Predictive Back（予測型戻る：Android 14〜16）対応**:
  - **`Api33BackWrapper.java`（API 33+）**: `OnBackInvokedDispatcher` を登録し、ドロワーやモーダル開閉状態と戻る操作を整合させます（API 32 以下は `onBackPressed()` を使用）。
* **テーマ分岐と動的切替**:
  - `values/styles.xml` では `Theme.NoTitleBar`、`values-v21/styles.xml` では `Theme.Material.NoActionBar`（ライト時は `Theme.Material.Light.NoActionBar`）を継承し、API 21+ でテキスト選択ツールバーやシステムダイアログが旧式のままになるのを防ぎます。
  - アプリ内のダーク/ライト動的切替時は `Activity.recreate()`（API 11+）に依存せず、**ビュー配色・`Drawable` の即時再適用（または API 9〜10 での `Intent` 再起動）** により全世代安全に切り替えます。
* **API 9 描画の細部ルール**:
  - **アイコン**: `mdpi`〜`xxhdpi` のモノクロフラット PNG を用意し、`Drawable.mutate()` を呼んだ上で `setColorFilter(..., PorterDuff.Mode.SRC_IN)`（API 1〜）を適用。
  - **入力欄の標準枠除去**: API 9 の `EditText` はデフォルトでオレンジ枠が付くため、`setBackgroundDrawable(null)` でクリアして親のピル背景と馴染ませます。
  - **アニメーション**: `ValueAnimator`（API 11〜）の代わりに `TranslateAnimation` / `AlphaAnimation`（API 1〜）や軽量 `Handler` ループを使用します。

---

## 3. ハイブリッド通信アーキテクチャ（世代別アプローチ）

単一 APK のまま、OS の暗号能力と設定に応じて通信経路を切り替えます。

```mermaid
flowchart TD
    App["HauntChat<br>(RawHttpClient: Socket / SSLSocket + SSE)"] --> Check{"接続モード / OS バージョン"}
    
    Check -->|"API 21 〜 36<br>(自動: 直接接続 / 任意でプロキシ)"| Direct21["【直接接続モード】<br>OS標準 TLS 1.2/1.3<br>+ 複合 TrustManager (System + PEM)<br>+ HostnameVerifier 明示検証"]
    
    Check -->|"API 16 〜 19<br>(自動: 中継の URL があればプロキシ、なければ直接 / 任意で切替)"| Mode16{"設定選択"}
    Mode16 -->|"中継の URL を設定している"| Proxy["【プロキシ中継モード】<br>companion-proxy (LAN 内の PC) へ<br>HTTP + X-Proxy-Token"]
    Mode16 -->|"中継の URL が空 / 直接を選択"| Direct16["【TLS 1.2 強制モード】<br>Tls12SocketFactory<br>+ 複合 TrustManager + HostnameVerifier"]
    
    Check -->|"API 9 〜 15<br>(自動: 中継の URL があればプロキシ、なければ直接)"| Mode9{"設定選択"}
    Mode9 -->|"中継の URL を設定している"| Proxy
    Mode9 -->|"中継の URL が空"| Direct9["【直接接続モード】<br>端末の TLS 1.0 で直接接続<br>(つながる会社は限られる)"]
    
    Direct21 --> Cloud["Gemini / OpenAI / Claude / OpenRouter"]
    Direct16 --> Cloud
    Direct9 --> Cloud
    Proxy -->|"TLS 1.3 終端・非圧縮 SSE 中継"| Cloud
```

### 3.1 自前軽量 HTTP/1.1 + SSE クライアント（`RawHttpClient.java`）
Android 2.3 の `HttpURLConnection` のバッファリング遅延を回避し、OkHttp 4+（API 21+）に依存しないよう、標準 `Socket` / `SSLSocket` 直結の超軽量 HTTP/1.1 + SSE クライアントを実装します。

* **ホスト名検証と SNI の必須化（セキュリティ要件）**:
  - 生の `SSLSocket` はデフォルトでサーバー証明書のホスト名検証を行わないため、API 21〜23 を含め、TLS ハンドシェイク直後に **`HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)`** を必ず実行します。また SNI（`SSLSocketFactory` / `setHostname`）が送出されることを実機・単体テストで検証します。
* **HTTP/1.1 応答処理と Keep-Alive 方針**:
  - `Transfer-Encoding: chunked` だけでなく、API エラー時や非ストリーミング時の **`Content-Length` 応答**、`Connection: close` による EOF 終端、およびステータスコード別のボディ読み取りに対応します。
  - SSE 中断後のソケット汚染や復帰時の `Broken pipe` を防ぐため、API リクエストは原則 **`Connection: close`** とし、都度クリーンなソケットを使用します。
* **バイト境界対応 SSE パーサ**:
  - `data: {...}\n\n` に加え、**`\r\n` 改行**、**`event:` 行（Anthropic Claude 必須）**、**`: keepalive` コメント行（OpenRouter 等）** を正しく処理します。
  - チャンクや TCP パケットの境界で UTF-8 マルチバイト文字や行が分断されても文字化けしないよう、**バイト単位バッファリングで行終端まで蓄積してから UTF-8 デコード** を行います。
* **3 段階タイムアウトと確実な即時停止**:
  - `connectTimeout`（例: 10秒）、初回応答待ち `initialReadTimeout`（Thinking モデルの初回無音を考慮し 60〜90秒）、チャンク間アイドル `streamIdleTimeout`（例: 30秒）を分離して管理します。
  - 停止ボタン押下時は `socket.shutdownInput()` と `socket.close()` を併用し、適度な `setSoTimeout` と組み合わせて旧 Dalvik 環境でも待機スレッドを即座に終了させます。
* **UI スロットリング更新**:
  - 1 トークンごとに描画すると古い CPU が飽和するため、**50ms〜80ms 間隔でバッファをまとめて UI 反映** します。

### 3.2 複合証明書ストア（`BundledTrustManager.java`）
* **PEM 形式への統一**: BKS 形式は Android 世代間でフォーマット非互換（v1/v2）を起こしやすいため、**`assets/cacerts.pem`（ISRG Root X1 / GTS 等）を `CertificateFactory` で読み込む方式** に統一します。
* **システム ＋ 同梱の複合検証**: 同梱証明書だけでは社内プロキシや自己署名ローカル HTTPS に接続できなくなるため、**「端末のシステム TrustStore」と「同梱 PEM TrustStore」の両方を照合し、いずれかで検証成功すれば信頼する複合 `X509TrustManager`** を構成します。

---

## 4. AI チャット機能仕様とモジュール構成

### 4.1 搭載機能一覧
| カテゴリ | 搭載機能 | 実装方式（API 9〜36 互換） |
| :--- | :--- | :--- |
| **API / モデル** | Gemini / OpenAI / Claude / OpenRouter / Ollama 切替<br>モデル一覧取得＆検索ピッカー | プロバイダ別アダプタ ＋ `org.json`（API 1〜）<br>メモリ節約型リスト（`ViewHolder` パターン） |
| **鍵・機密保護** | API キー・プロキシトークンの安全な保存 | API 23+：`AndroidKeyStore`（AES-GCM）暗号化保存<br>API 9〜22：難読化＋任意パスコードロック<br>`android:allowBackup="false"`（バックアップ流出防止） |
| **最初の案内** | API 21 以降: OpenRouter にブラウザーでログインしてキーを受け取る<br>API 20 以前: Gemini のキーの取り方を案内して入力 | OAuth PKCE。戻り先は端末の中の `http://localhost:<空いた番号>/callback`（ログインの間だけ、最長 30 分）<br>途中の情報は `SecurePrefManager` に保存し、プロセスが終わっても再開<br>API 21〜33 はログインの間だけフォアグラウンドサービス |
| **会話体験** | リアルタイム SSE ストリーミング表示 ＋ 停止<br>条件付き自動リトライ<br>Thinking（思考プロセス）折りたたみピル | `RawHttpClient`（50〜80ms スロットリング）<br>**初回チャンク前の接続/`429`/`5xx` のみ** 指数バックオフ（`400/401/403` はエラー JSON の `error.message` 等を抽出表示して即停止、SSE 途中切断時は受信済み文を保持し手動再試行） |
| **Markdown** | 見出し（H1〜H3）、太字、斜体、引用縦線、箇条書き<br>2段構造コードブロック ＋ ワンタップコピー | 本文は `SpannableStringBuilder` ＋ 自前 `LeadingMarginSpan`（API 9 で崩れやすい `QuoteSpan` 回避）<br>**コードブロックは別 View に分離**（API 9 `ListView` の `StaticLayout` 落ち回避＋横スクロール両立） |
| **履歴管理** | 複数スレッド管理、タイトル自動生成/編集、削除<br>会話内テキスト検索<br>Markdown / JSON エクスポート・インポート | `SQLiteOpenHelper`（API 1〜）＋ `LIKE '%...%'` 検索（日本語 FTS 非搭載対策）<br>※エクスポート対象は会話・システムプロンプトのみ（**API キー・トークン除外**）<br>API 19+：SAF（`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`）＋自前 `ContentProvider` 共有<br>API 9〜18：外部ストレージ書込（`maxSdkVersion="18"`） |
| **マルチモーダル** | 画像添付（Vision 対応モデルのみ有効化）<br>テキスト / コードファイル添付（`.txt`, `.md`, `.json` 等） | 画像選択は `ACTION_GET_CONTENT` / Photo Picker（`READ_MEDIA_IMAGES` 不要）<br>EXIF 回転補正＋段階リサイズ→アプリ内ファイル保存（DB にはパスのみ）<br>テキスト添付は上限サイズ（例：100KB）で制限・バイナリ判定 |
| **音声・指示** | AI 回答の音声読み上げ（TTS）<br>音声入力ボタン<br>システムプロンプト管理 | `TextToSpeech`（API 4〜・Markdown記号除去後に発話）<br>`RecognizerIntent`（API 3〜）<br>起動時に利用可否を事前判定し非搭載端末ではボタンを無効化/非表示 |

### 4.2 プロバイダ差異の吸収ルール
* **認証・ヘッダ設計**:
  - **Google Gemini**: URL クエリ `?key=` を使うとプロキシのログにキーが露出するため、**`x-goog-api-key` ヘッダ** を使用し、`:streamGenerateContent?alt=sse` で受信します。
  - **Anthropic Claude**: `x-api-key` と必須の **`anthropic-version`** ヘッダを付与し、`event:` に応じた `content_block_delta` / `thinking_delta` を解析します。
  - **OpenAI / OpenRouter / Ollama**: `Authorization: Bearer` を使用し、`choices[0].delta.content` および `reasoning_content` 等を解析します。
* **ペイロード差異**: `system` プロンプトの配置、ロール名（`assistant` vs `model`）、Vision 画像 JSON スキーマをアダプタ層で統一変換します。また非 Vision モデル選択時は画像添付ボタンを無効化（または警告表示）します。
* **タイトル自動生成**: 新規スレッドの初回応答完了後に非同期で要約リクエスト（現行モデルまたは設定上の軽量モデル）を投げ、失敗・タイムアウト時はユーザーの初回入力先頭 25 文字にフォールバックします。

### 4.3 クラス構造図
```mermaid
graph LR
    Main[MainActivity] --> Drawer[SlidePanelContainer]
    Main --> List[ChatListView + MessageAdapter]
    Main --> Input[FloatingPillComposer]
    Main --> Insets["Api20/Api30InsetsWrapper<br>& Api33BackWrapper"]
    
    Main --> DB[ChatDatabaseHelper<br>SQLiteOpenHelper]
    Main --> KeyStore[SecurePrefManager<br>KeyStore / 難読化]
    Main --> Net[LlmDispatcher + ProviderAdapters]
    
    Net -->|"Gemini / OpenAI / Claude / Ollama"| HTTP[RawHttpClient<br>Socket / SSLSocket + SSE]
    HTTP --> Trust[BundledTrustManager<br>System + PEM CA]
    
    List --> MD[NativeMarkdownRenderer<br>本文Spannable + コードView分離]
    Main --> TTS[VoiceHelper<br>TTS & RecognizerIntent]
```

### 4.4 24MB Dalvik ヒープを守るメモリ管理ルール
1. **表示メッセージのウィンドウ制御**: 長大スレッドは直近 40〜60 件のみ初期バインドし、上端スクロールで過去分を遅延ロードします。
2. **Markdown 描画負荷とキャッシュ制御**:
   - ストリーミング中は軽量テキスト表示（または最小限の装飾）にとどめ、応答確定後にフル Markdown 変換を行います。
   - 変換済み `Spannable` は **件数上限（20〜30 件）＋ 合計文字数上限（例：10 万文字）** を持つ LRU キャッシュで管理し、長文連投時のメモリ圧迫を防ぎます。
   - 50〜80ms スロットリング更新時の `StringBuilder` / バッファは極力再利用し、旧 Dalvik の GC スパイクを抑えます。
3. **画像デコードと DB `CursorWindow` 回避**:
   - Vision 添付画像の原寸デコードは厳禁です。`ExifInterface` で向きを取得後、`inJustDecodeBounds` → `inSampleSize`（2 のべき乗丸め考慮）→ 必要に応じ `createScaledBitmap` で最終長辺（**API 21+ は 1024px、API 9〜19 は 512〜768px 推奨・設定可**）へ縮小し、元 `Bitmap` を即 `recycle()` します。透過不要時は `Bitmap.Config.RGB_565` を優先します。
   - SQLite の `CursorWindow`（約 2MB 上限）によるクラッシュを防ぐため、**画像データや Base64 文字列を DB に保存せず、圧縮 JPEG をアプリ内ストレージに保存して DB にはファイルパスのみ記録** します。Base64 変換は送信直前に行い、送信完了後に参照を即破棄します。

---

## 5. コンパニオン・中継プロキシ（正式採用：API 9〜19 向け同梱ツール）

Android 2.3〜4.4（API 9〜19）の端末でも最新モデル（Gemini / Claude / OpenAI / Cloudflare 背後サーバー）を制限ゼロ・高速に使うため、プロジェクト内の `companion-proxy/` フォルダに **PC / Raspberry Pi 上で動く軽量中継プログラムを正式同梱** します。

### 5.1 設計方針（セットアップの手間ゼロ）
* **外部ライブラリ不要（Python 3 標準ライブラリのみ）**: `ThreadingHTTPServer` と `http.client.HTTPSConnection` のみで構成し、`pip install` 不要で Windows / macOS / Linux から 1 コマンド（または `start-proxy.cmd` ダブルクリック）で即起動可能にします。
* **非圧縮ストリーミング転送**: PC 側が外部 AI サーバーと最新の **TLS 1.3** で通信し、得られた SSE ストリームを `Accept-Encoding: identity`（非圧縮）で古い端末へそのまま流すことで、端末側の暗号処理・解凍負荷をゼロにします。
* **上流ソケットの即時解放**: 端末側が生成停止や切断を行った場合、プロキシ側も上流の `HTTPSConnection` を即座に閉じ、無駄なトークン消費と通信待ちを防ぎます。

### 5.2 プロキシ機能・セキュリティ仕様
* **2 つの認証・中継モード**:
  1. **代理認証モード（推奨）**: API キーをプロキシ起動側の環境変数／ローカル設定ファイルに置き、端末からは `X-Proxy-Token` のみを送信します。プロキシは `X-Target-URL` のホスト名（または `X-Provider-Id` ヘッダ）からプロバイダを識別し、対応する認証ヘッダ（`x-goog-api-key` / `x-api-key` / `Authorization: Bearer`）を上流リクエストへ注入します（端末送信の認証ヘッダは破棄・上書き）。これにより LAN 上を平文 HTTP で API キーが流れるリスクを排除できます。
  2. **ヘッダ透過モード**: 端末から `POST /proxy` 宛てに `X-Target-URL` と `Authorization` / `x-api-key` 等を送る方式（家庭内閉域 LAN 向け注意書き付き）。
* **厳格な SSRF 防止**: `X-Target-URL` は単純な文字列一致ではなく **`urllib.parse.urlparse` で解析し、スキーム（原則 `https` のみ）・`user@host` 禁止・許可ドメインリストとのホスト名完全一致** を検証します。**ループバック（`127.0.0.1` / `localhost`）やリンクローカル／クラウドメタデータ IP（`169.254.169.254`）はデフォルト拒否** とし、プロキシ経由でローカル Ollama 等へ繋ぐ場合のみ明示オプトイン（または 5.3 節の直結バイパス推奨）とします。また上流からの **HTTP リダイレクト自動追従は無効** とします。
* **LAN 内トークン認証と総当たり対策**: 起動時に十分なエントロピーを持つランダム接続トークン（＋表示用設定ガイド）と PC のローカル IP（例：`http://192.168.1.15:8787`）を表示し、不正トークンの連続試行に対するレート制限／ロックアウトを設けます。
* **疎通テスト（`/health`）**: アプリの設定画面に「プロキシ接続テスト」ボタンを配置し、ワンタップで PC との疎通を確認できます。

### 5.3 アプリ側の接続モード設定
* **接続モード切替**: `自動（API 21+ は直接 / API 20 以下は中継の URL があればプロキシ、なければ直接）`・`常に直接`・`常にプロキシ` の 3 択を提供します。
* **ローカルアドレス例外と平文 HTTP ガード**: `常にプロキシ` 選択時でも「LAN 内 Ollama 等への直結をバイパスする」オプションを用意します。なお `RawHttpClient` は生 `Socket` を使うため OS の `NetworkSecurityPolicy` に依存せず、**アプリコード側で `http://` 通信先をプライベート IP / `localhost` / 設定済みプロキシ宛のみに限定し、外部インターネットへの平文 HTTP 送信を遮断する仕組みを主防衛線** とします。

---

## 6. 開発・ビルド規約チェックリスト（API 9〜36 単一 APK 向け）

1. **ビルド設定 (`build.gradle` / `gradle.properties`)**:
   - `minSdk = 9`, `targetSdk = 36`, `compileSdk = 36`
   - `compileOptions` で Java 8 を指定しつつ、`coreLibraryDesugaringEnabled = false` を維持。
   - AGP 9 使用時は `gradle.properties` に `android.builtInKotlin=false`（`uses-sdk` は Manifest に書かない）。
   - R8（`minifyEnabled true`）を有効化し、シングル DEX 内に圧縮。Wrapper クラス用 Keep ルールと実機・エミュレータ検証を必須化。
2. **禁止 API・構文（API 9 で即クラッシュする罠）**:
   - `StandardCharsets.UTF_8`（API 19〜）→ `"UTF-8"` 文字列を使用。
   - `Objects.requireNonNull` / `Objects.equals`（API 19〜）→ 自前 null チェック。
   - **`try-with-resources` の `Cursor` / `SQLiteDatabase` / `TypedArray` への使用**（`AutoCloseable` は API 19〜、これらは API 16 未満で `Closeable` 未実装のため `VerifyError`）→ 明示的 `try-finally` で `close()`。
   - `ValueAnimator` / `ObjectAnimator`（API 11〜）→ `Animation`（API 1〜）または `Handler`。
   - `android.content.ClipboardManager`（API 11〜）→ API 11 未満は `android.text.ClipboardManager` を Wrapper クラス経由で呼び分け。
3. **Manifest 必須属性**:
   - `<activity android:name=".MainActivity" android:exported="true" android:windowSoftInputMode="adjustResize">`（※API 30+ は `Api30InsetsWrapper` による IME インセット制御を優先）
   - `android:allowBackup="false"`（API 31+ 用 `android:dataExtractionRules` も設定）
   - `android:usesCleartextTraffic="true"`（※ユーザー入力の任意 LAN IP を接続可能にするため `network_security_config.xml` での一律遮断は行わず、`RawHttpClient` コードレベル検証で非ローカル HTTP を遮断）
   - `<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="18" />`
   - `<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />`（OpenRouter のログインの間だけ使う）
4. **APK 整合・署名**（※Gradle `signingConfigs` 利用時は自動実行、以下は手動/CI 署名および `apksigner verify` 確認時の基準）:
   - `zipalign -p 4 app-unsigned.apk app-aligned.apk`
   - `apksigner sign --min-sdk-version 9 --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true ...`

---

## 7. 開発ステップ（マイルストーン）

1. **Phase 1（ビルドスパイクと最新ミニマル UI 骨格）**:
   - まず **`minSdk 9` / `targetSdk 35/36` / Pure Java / R8 有効での最小ビルド＆起動スパイク** を通し、DEX 数・署名・Edge-to-Edge を検証。
   - 続いてダーク/ライトのクリーン UI、システムバーアイコン制御、モデルピル、ボトム浮遊ピル入力欄、スライド履歴ドロワー、`Api20/Api30InsetsWrapper`、`Api33BackWrapper` を実装。
2. **Phase 2（通信エンジン・プロバイダ・コンパニオンプロキシ）**:
   - `RawHttpClient`（ホスト名検証・バイト境界 SSE・3 段階タイムアウト・停止機能）、`BundledTrustManager`（システム＋PEM 複合）、`SecurePrefManager`、各プロバイダアダプタ（Gemini / OpenAI / Claude / OpenRouter / Ollama）、接続モード切替、および `companion-proxy/proxy.py`（代理認証・厳格 SSRF 対策・`start-proxy.cmd` 含む）を実装。
3. **Phase 3（Markdown・履歴・マルチモーダル）**:
   - `NativeMarkdownRenderer`（本文 `Spannable` ＋コードブロック View 分離、Thinking 折りたたみ、文字数上限付きキャッシュ）、`SQLiteOpenHelper`（`LIKE` 検索・SAF 連携）、画像 EXIF 補正＆ファイル保存リサイズ（Vision）、テキスト添付上限制御、TTS 読み上げ（端末能力判定付き）を実装。
4. **Phase 4（仕上げ・配布準備）**:
   - R8 縮小検証、LinearAlloc / ヒープ実測、`zipalign`＋`v1/v2/v3` 署名、実機テスト（Xperia arc / Android 5+ / Android 15/16）。
