# HauntChat — Companion Relay Proxy (`companion-proxy`)

Android 2.3〜4.4（API 9〜19）などのレガシー端末から最新の AI API（Google Gemini / Anthropic Claude / OpenAI / OpenRouter / Groq 等）へ安全・高速に接続するための軽量中継プロキシです。

## 特長

- **外部ライブラリ不要（`pip install` 不要）**: Python 3 標準ライブラリ（`ThreadingHTTPServer`, `http.client`, `ssl` 等）のみで動作します。
- **TLS 1.2 / 1.3 終端 ＋ 非圧縮 SSE ストリーミング**: PC 側が最新の TLS 1.2/1.3 で上流 AI サーバーと通信し、`Accept-Encoding: identity` で解凍・暗号負荷ゼロの SSE ストリームを端末へ即時転送します。
- **生成停止時の上流即時切断**: 端末側で生成停止や通信切断が行われると、プロキシ側も上流ソケットを即座に `close()` して無駄なトークン消費を防ぎます。
- **2 つの認証モード**:
  1. **代理認証モード（推奨）**: API キーを PC 側の環境変数または `config.json` に置き、端末からは `X-Proxy-Token` のみを送信します。LAN 上を平文 HTTP で API キーが流れません。
  2. **ヘッダ透過モード**: 端末から送られた `Authorization` / `x-api-key` / `x-goog-api-key` 等を上流へ中継します（閉域家庭内 LAN 向け）。
- **厳格な SSRF 対策と総当たり対策**:
  - `X-Target-URL` は `urllib.parse.urlparse` で厳密検証し、`user@host`、未許可ドメイン、平文 `http://`（外部向け）、ループバック（`127.0.0.1` / `localhost`）、リンクローカル／メタデータ IP（`169.254.169.254` 等）を拒否します。
  - 上流からの HTTP リダイレクト（3xx）は自動追従しません。
  - `X-Proxy-Token` の連続失敗（既定: 同一 IP から 5 回失敗）で一時ロックアウト（既定: 60 秒・HTTP `429`）を行います。

---

## クイックスタート

### Windows
`companion-proxy/start-proxy.cmd` をダブルクリックして起動します。  
コマンドラインから引数を渡す場合:
```cmd
cd companion-proxy
start-proxy.cmd --port 8787
```

### macOS / Linux / Raspberry Pi
```bash
cd companion-proxy
chmod +x start-proxy.sh
./start-proxy.sh
```
または直接 Python 3 で起動:
```bash
python3 companion-proxy/proxy.py
```

起動すると、コンソールに以下のような接続情報が表示されます:
- **Proxy URL**: `http://192.168.x.x:8787`
- **X-Proxy-Token**: 自動生成された 32 文字のランダムトークン（または `--token` / `--pin` 指定値）
- **Delegated Auth Providers**: 環境変数／設定ファイルで読み込まれたプロバイダ一覧

Android アプリ側のプロキシ設定に Proxy URL とトークンを入力し、「プロキシ接続テスト」（`GET /health`）で疎通を確認してください。

---

## 代理認証モードの設定（推奨）

PC 側に API キーを設定すると、端末側に API キーを保存・送信せずに AI API を利用できます。

### 1. 環境変数で指定する
| プロバイダ | `X-Provider-Id` / ホスト名 | 環境変数 | 注入される上流ヘッダ |
| :--- | :--- | :--- | :--- |
| Google Gemini | `gemini` (`generativelanguage.googleapis.com`) | `GEMINI_API_KEY` | `x-goog-api-key` |
| Anthropic Claude | `anthropic` (`api.anthropic.com`) | `ANTHROPIC_API_KEY` | `x-api-key` |
| OpenAI | `openai` (`api.openai.com`) | `OPENAI_API_KEY` | `Authorization: Bearer ...` |
| OpenRouter | `openrouter` (`openrouter.ai`) | `OPENROUTER_API_KEY` | `Authorization: Bearer ...` |
| Groq | `groq` (`api.groq.com`) | `GROQ_API_KEY` | `Authorization: Bearer ...` |

PowerShell の例:
```powershell
$env:GEMINI_API_KEY = "AIza..."
$env:OPENAI_API_KEY = "sk-..."
python companion-proxy/proxy.py
```

bash / zsh の例:
```bash
export GEMINI_API_KEY="AIza..."
export ANTHROPIC_API_KEY="sk-ant-..."
./companion-proxy/start-proxy.sh
```

### 2. JSON 設定ファイル（`config.json`）を使う
`companion-proxy/config.json` を作成するか `--config path/to/config.json` を指定します（環境変数が設定されている場合は環境変数が優先されます）。

```json
{
  "port": 8787,
  "allow_local": false,
  "prefer_delegated": false,
  "allowed_hosts": [],
  "api_keys": {
    "gemini": "AIza...",
    "anthropic": "sk-ant-...",
    "openai": "sk-...",
    "openrouter": "sk-or-..."
  }
}
```

> **注意**: `config.json` に API キーや固定トークンを記載する場合は、絶対に Git リポジトリへコミットしないでください。

### 代理認証が発動する条件
以下のいずれかに該当すると代理認証モードになり、端末が送信した認証ヘッダは破棄・上書きされます:
1. 端末から `X-Delegated-Auth: 1` が送信されたとき（キー未設定時は安全のため `401` エラーを返却）。
2. PC 側に該当プロバイダのキーが設定されており、端末側が認証ヘッダを送っていないとき。
3. `--prefer-delegated`（または `PROXY_PREFER_DELEGATED=1`）を有効にしているとき。

---

## コマンドライン引数 / 環境変数

| 引数 | 環境変数 | 既定値 | 説明 |
| :--- | :--- | :--- | :--- |
| `--host` | `PROXY_HOST` | `0.0.0.0` | バインドする IP アドレス |
| `--port` | `PROXY_PORT` | `8787` | 待受ポート番号 |
| `--token` | `PROXY_TOKEN` | ランダム32文字 | 固定の `X-Proxy-Token` を指定 |
| `--pin` | - | - | 端末入力しやすい任意の PIN / パスコードをトークンとして使用 |
| `--config` | `PROXY_CONFIG` | `companion-proxy/config.json` | JSON 設定ファイルのパス |
| `--allow-local` | `PROXY_ALLOW_LOCAL` | `false` | LAN 内プライベート IP（`192.168.x.x`, `10.x.x.x` 等、Ollama 用）への `http`/`https` 中継を許可。**`169.254.169.254` と `127.0.0.1` / `localhost` は常に拒否** |
| `--allow-host` | `PROXY_ALLOWED_HOSTS` | - | 追加で許可する外部 HTTPS ドメイン（複数回またはカンマ区切り） |
| `--prefer-delegated` | `PROXY_PREFER_DELEGATED` | `false` | 設定済みキーがあれば端末側キーより常に優先 |
| `--ca-file` | `PROXY_CA_FILE` | システム CA | 上流 TLS 検証用のカスタム CA PEM ファイル |
| `--rate-limit-attempts` | - | `5` | ロックアウトまでの認証失敗回数 |
| `--lockout-seconds` | - | `60` | ロックアウト秒数 |
| `--quiet` | - | `false` | リクエストログ出力を抑制 |

---

## API エンドポイント仕様

- **`GET /health`**
  - ヘッダ: `X-Proxy-Token: <token>`
  - 応答例 (`200 OK`):
    ```json
    {
      "ok": true,
      "delegated_providers": ["anthropic", "gemini", "openai"],
      "allow_local": false,
      "prefer_delegated": false,
      "allowed_hosts": ["api.anthropic.com", "api.openai.com", "..."]
    }
    ```
- **`POST /proxy`**（モデル一覧取得などには `GET /proxy` または `X-Target-Method: GET` も利用可）
  - 必須ヘッダ:
    - `X-Proxy-Token`: 起動時に表示されたトークン
    - `X-Target-URL`: 上流の完全な URL（例: `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse`）
  - 任意ヘッダ:
    - `X-Provider-Id`: `gemini`, `anthropic`, `openai`, `openrouter`, `groq` 等
    - `X-Delegated-Auth`: `1` で代理認証を強制

---

## セキュリティ上の注意書き

1. **必ず信頼できる家庭内・閉域 LAN 内でのみ使用してください。** ルーターのポート開放等でインターネットへ公開しないでください。
2. 端末〜プロキシ間は古い Android 互換のため平文 HTTP で通信します。公衆 Wi-Fi など信用できないネットワーク上で使用する場合は、代理認証モードを必ず併用し、VPN（Tailscale / WireGuard 等）越しに接続することを推奨します。
3. `--allow-local` は同一 LAN 内の Ollama 等への接続用です。クラウドメタデータ IP（`169.254.169.254`）やループバック（`127.0.0.1` / `localhost`）は `--allow-local` 有効時でも常にブロックされます。

---

## ライセンス / License

この中継（`companion-proxy/`）は、アプリと同じ **GPL-3.0-or-later** です。全文はリポジトリの [LICENSE](../LICENSE)、表記は [NOTICE](../NOTICE) にあります。外部のライブラリは使っていません（Python 3 の標準ライブラリだけ）。

The relay (`companion-proxy/`) is licensed under **GPL-3.0-or-later**, the same as the app. See [LICENSE](../LICENSE) and [NOTICE](../NOTICE) at the repository root. It has no third-party dependencies (Python 3 standard library only).
