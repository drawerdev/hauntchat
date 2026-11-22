#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Unit and integration tests for companion-proxy/proxy.py (Python 3 stdlib only)."""

from __future__ import annotations

import base64
import hashlib
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import secrets
import socket
import ssl
import sys
import tempfile
import threading
import time
import unittest
from typing import Dict, List, Optional, Tuple
from unittest import mock

# Ensure companion-proxy/ is importable regardless of cwd.
PROXY_DIR = os.path.dirname(os.path.abspath(__file__))
if PROXY_DIR not in sys.path:
    sys.path.insert(0, PROXY_DIR)

import proxy  # noqa: E402


# ---------------------------------------------------------------------------
# Pure-Python stdlib ECDSA P-256 self-signed X.509 v3 certificate generator
# (Avoids external openssl CLI or third-party packages in tests.)
# ---------------------------------------------------------------------------

_P256_P = 0xFFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF
_P256_A = _P256_P - 3
_P256_N = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551
_P256_GX = 0x6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296
_P256_GY = 0x4FE342E2FE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5


def _ec_add(
    p1: Optional[Tuple[int, int]], p2: Optional[Tuple[int, int]]
) -> Optional[Tuple[int, int]]:
    if p1 is None:
        return p2
    if p2 is None:
        return p1
    x1, y1 = p1
    x2, y2 = p2
    if x1 == x2 and (y1 + y2) % _P256_P == 0:
        return None
    if p1 == p2:
        slope = (3 * x1 * x1 + _P256_A) * pow(2 * y1, -1, _P256_P) % _P256_P
    else:
        slope = (y2 - y1) * pow(x2 - x1, -1, _P256_P) % _P256_P
    x3 = (slope * slope - x1 - x2) % _P256_P
    y3 = (slope * (x1 - x3) - y1) % _P256_P
    return (x3, y3)


def _ec_mul(k: int, point: Tuple[int, int]) -> Tuple[int, int]:
    res: Optional[Tuple[int, int]] = None
    cur: Optional[Tuple[int, int]] = point
    while k:
        if k & 1:
            res = _ec_add(res, cur)
        cur = _ec_add(cur, cur)  # type: ignore[arg-type]
        k >>= 1
    assert res is not None
    return res


def _der_len(n: int) -> bytes:
    if n < 0x80:
        return bytes([n])
    raw = n.to_bytes((n.bit_length() + 7) // 8, "big")
    return bytes([0x80 | len(raw)]) + raw


def _der_tlv(tag: int, value: bytes) -> bytes:
    return bytes([tag]) + _der_len(len(value)) + value


def _der_int(val: int) -> bytes:
    if val == 0:
        raw = b"\x00"
    else:
        raw = val.to_bytes((val.bit_length() + 7) // 8, "big")
        if raw[0] & 0x80:
            raw = b"\x00" + raw
    return _der_tlv(0x02, raw)


def _der_oid(oid_str: str) -> bytes:
    parts = [int(x) for x in oid_str.split(".")]
    out = bytearray([40 * parts[0] + parts[1]])
    for val in parts[2:]:
        if val == 0:
            out.append(0)
            continue
        chunks = []
        while val:
            chunks.append(val & 0x7F)
            val >>= 7
        chunks.reverse()
        for i, c in enumerate(chunks):
            out.append(c | (0x80 if i < len(chunks) - 1 else 0))
    return _der_tlv(0x06, bytes(out))


def _der_seq(*items: bytes) -> bytes:
    return _der_tlv(0x30, b"".join(items))


def _der_set(*items: bytes) -> bytes:
    return _der_tlv(0x31, b"".join(items))


def _der_bit_string(data: bytes) -> bytes:
    return _der_tlv(0x03, b"\x00" + data)


def _der_octet_string(data: bytes) -> bytes:
    return _der_tlv(0x04, data)


def _pem_wrap(label: str, der: bytes) -> str:
    b64 = base64.encodebytes(der).decode("ascii")
    return f"-----BEGIN {label}-----\n{b64}-----END {label}-----\n"


def generate_self_signed_cert_pem(
    common_name: str,
    san_dns: List[str],
    san_ips: Optional[List[str]] = None,
) -> Tuple[str, str]:
    """Generate an ephemeral P-256 EC private key PEM and self-signed X.509 v3 cert PEM."""
    d = secrets.randbelow(_P256_N - 1) + 1
    qx, qy = _ec_mul(d, (_P256_GX, _P256_GY))
    pub_uncompressed = b"\x04" + qx.to_bytes(32, "big") + qy.to_bytes(32, "big")

    # SEC1 ECPrivateKey (RFC 5915)
    ec_priv_der = _der_seq(
        _der_int(1),
        _der_octet_string(d.to_bytes(32, "big")),
        _der_tlv(0xA0, _der_oid("1.2.840.10045.3.1.7")),  # prime256v1
        _der_tlv(0xA1, _der_bit_string(pub_uncompressed)),
    )
    # Wrap in PKCS#8 PrivateKeyInfo
    pkcs8_der = _der_seq(
        _der_int(0),
        _der_seq(_der_oid("1.2.840.10045.2.1"), _der_oid("1.2.840.10045.3.1.7")),
        _der_octet_string(ec_priv_der),
    )

    sig_alg = _der_seq(_der_oid("1.2.840.10045.4.3.2"))  # ecdsa-with-SHA256
    name_rdn = _der_seq(
        _der_set(
            _der_seq(
                _der_oid("2.5.4.3"),  # commonName
                _der_tlv(0x0C, common_name.encode("utf-8")),
            )
        )
    )
    validity = _der_seq(
        _der_tlv(0x17, b"240101000000Z"),
        _der_tlv(0x17, b"491231235959Z"),
    )
    spki = _der_seq(
        _der_seq(_der_oid("1.2.840.10045.2.1"), _der_oid("1.2.840.10045.3.1.7")),
        _der_bit_string(pub_uncompressed),
    )

    san_entries: List[bytes] = [_der_tlv(0x82, dns.encode("ascii")) for dns in san_dns]
    for ip_str in san_ips or []:
        import ipaddress

        san_entries.append(_der_tlv(0x87, ipaddress.ip_address(ip_str).packed))
    san_ext = _der_seq(
        _der_oid("2.5.29.17"),
        _der_octet_string(_der_seq(*san_entries)),
    )
    bc_ext = _der_seq(
        _der_oid("2.5.29.19"),
        _der_tlv(0x01, b"\xff"),  # critical = TRUE
        _der_octet_string(_der_seq(_der_tlv(0x01, b"\xff"))),  # cA = TRUE
    )
    extensions = _der_tlv(0xA3, _der_seq(bc_ext, san_ext))

    serial = secrets.randbits(63) | 1
    tbs = _der_seq(
        _der_tlv(0xA0, _der_int(2)),  # v3
        _der_int(serial),
        sig_alg,
        name_rdn,
        validity,
        name_rdn,
        spki,
        extensions,
    )

    digest = int.from_bytes(hashlib.sha256(tbs).digest(), "big")
    while True:
        k = secrets.randbelow(_P256_N - 1) + 1
        rx, _ = _ec_mul(k, (_P256_GX, _P256_GY))
        r = rx % _P256_N
        if r == 0:
            continue
        s = (pow(k, -1, _P256_N) * (digest + r * d)) % _P256_N
        if s != 0:
            break

    sig_der = _der_seq(_der_int(r), _der_int(s))
    cert_der = _der_seq(tbs, sig_alg, _der_bit_string(sig_der))
    return _pem_wrap("CERTIFICATE", cert_der), _pem_wrap("PRIVATE KEY", pkcs8_der)


# ---------------------------------------------------------------------------
# Local Mock Upstream HTTP/HTTPS Servers
# ---------------------------------------------------------------------------


class MockUpstreamState:
    """Thread-safe recorder for requests received by the mock upstream server."""

    def __init__(self) -> None:
        self.lock = threading.Lock()
        self.requests: List[Dict[str, object]] = []
        self.stream_aborted = threading.Event()
        self.first_chunk_sent = threading.Event()
        self.allow_second_chunk = threading.Event()


class MockUpstreamHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server: "MockUpstreamServer"  # type: ignore[assignment]

    def log_message(self, format: str, *args: object) -> None:
        pass

    def _record_request(self, body: bytes) -> Dict[str, object]:
        headers_lower = {k.lower(): v for k, v in self.headers.items()}
        entry: Dict[str, object] = {
            "method": self.command,
            "path": self.path,
            "headers": headers_lower,
            "body": body.decode("utf-8", errors="replace"),
        }
        with self.server.state.lock:
            self.server.state.requests.append(entry)
        return entry

    def _handle_any(self) -> None:
        cl = int(self.headers.get("Content-Length", "0") or "0")
        body = self.rfile.read(cl) if cl > 0 else b""
        entry = self._record_request(body)

        if self.path == "/sse":
            self.send_response(200, "OK")
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Transfer-Encoding", "chunked")
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True

            c1 = b'data: {"delta":"hello"}\n\n'
            self.wfile.write(f"{len(c1):x}\r\n".encode("ascii") + c1 + b"\r\n")
            self.wfile.flush()
            self.server.state.first_chunk_sent.set()

            # Wait until test client confirms receipt of chunk 1 before sending chunk 2.
            self.server.state.allow_second_chunk.wait(timeout=5.0)
            c2 = b'data: {"delta":"world"}\n\ndata: [DONE]\n\n'
            self.wfile.write(f"{len(c2):x}\r\n".encode("ascii") + c2 + b"\r\n0\r\n\r\n")
            self.wfile.flush()
            return

        if self.path == "/sse-slow":
            self.send_response(200, "OK")
            self.send_header("Content-Type", "text/event-stream")
            self.send_header("Transfer-Encoding", "chunked")
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True
            try:
                c1 = b"data: start\n\n"
                self.wfile.write(f"{len(c1):x}\r\n".encode("ascii") + c1 + b"\r\n")
                self.wfile.flush()
                self.server.state.first_chunk_sent.set()
                for i in range(60):
                    time.sleep(0.1)
                    pkt = f"data: tick-{i}\n\n".encode("utf-8")
                    self.wfile.write(f"{len(pkt):x}\r\n".encode("ascii") + pkt + b"\r\n")
                    self.wfile.flush()
            except OSError:
                self.server.state.stream_aborted.set()
            return

        if self.path == "/redirect":
            resp_body = b'{"redirected": true}'
            self.send_response(302, "Found")
            self.send_header("Location", "http://169.254.169.254/latest/meta-data/")
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(resp_body)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True
            self.wfile.write(resp_body)
            self.wfile.flush()
            return

        resp_payload = json.dumps(
            {
                "echo_path": self.path,
                "echo_method": self.command,
                "received_headers": entry["headers"],
                "received_body": entry["body"],
            }
        ).encode("utf-8")
        self.send_response(200, "OK")
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(resp_payload)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True
        self.wfile.write(resp_payload)
        self.wfile.flush()

    def do_GET(self) -> None:
        self._handle_any()

    def do_POST(self) -> None:
        self._handle_any()


class MockUpstreamServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, state: MockUpstreamState, ssl_ctx: Optional[ssl.SSLContext] = None) -> None:
        self.state = state
        super().__init__(("127.0.0.1", 0), MockUpstreamHandler)
        if ssl_ctx is not None:
            self.socket = ssl_ctx.wrap_socket(self.socket, server_side=True)


# ---------------------------------------------------------------------------
# Test Suite
# ---------------------------------------------------------------------------


class CompanionProxyTest(unittest.TestCase):
    MOCK_PUBLIC_IP = "93.184.216.34"
    MOCK_PRIVATE_LAN_IP = "192.168.50.10"

    @classmethod
    def setUpClass(cls) -> None:
        cls.tmpdir = tempfile.TemporaryDirectory()
        cert_pem, key_pem = generate_self_signed_cert_pem(
            common_name="api.openai.com",
            san_dns=[
                "api.openai.com",
                "generativelanguage.googleapis.com",
                "api.anthropic.com",
                "openrouter.ai",
                "api.groq.com",
            ],
            san_ips=["127.0.0.1"],
        )
        cls.cert_path = os.path.join(cls.tmpdir.name, "cert.pem")
        cls.key_path = os.path.join(cls.tmpdir.name, "key.pem")
        with open(cls.cert_path, "w", encoding="utf-8") as fh:
            fh.write(cert_pem)
        with open(cls.key_path, "w", encoding="utf-8") as fh:
            fh.write(key_pem)

        cls.server_ssl = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        cls.server_ssl.minimum_version = ssl.TLSVersion.TLSv1_2
        cls.server_ssl.load_cert_chain(certfile=cls.cert_path, keyfile=cls.key_path)
        cls.client_ssl = proxy.build_ssl_context(ca_file=cls.cert_path)

    @classmethod
    def tearDownClass(cls) -> None:
        cls.tmpdir.cleanup()

    def setUp(self) -> None:
        self.upstream_state = MockUpstreamState()
        self.mock_https = MockUpstreamServer(self.upstream_state, ssl_ctx=self.server_ssl)
        self.mock_https_port = self.mock_https.server_address[1]
        threading.Thread(target=self.mock_https.serve_forever, daemon=True).start()

        self.mock_http_state = MockUpstreamState()
        self.mock_http = MockUpstreamServer(self.mock_http_state, ssl_ctx=None)
        self.mock_http_port = self.mock_http.server_address[1]
        threading.Thread(target=self.mock_http.serve_forever, daemon=True).start()

        self.servers_to_close: List[proxy.CompanionProxyServer] = []

        # Route only our designated mock IPs to 127.0.0.1 so real SSRF checks run untouched.
        orig_create_conn = socket.create_connection

        def _routed_create_connection(address, timeout=socket._GLOBAL_DEFAULT_TIMEOUT, source_address=None):
            host, port = address
            if host == self.MOCK_PUBLIC_IP and port == self.mock_https_port:
                return orig_create_conn(("127.0.0.1", self.mock_https_port), timeout, source_address)
            if host == self.MOCK_PRIVATE_LAN_IP and port == self.mock_http_port:
                return orig_create_conn(("127.0.0.1", self.mock_http_port), timeout, source_address)
            return orig_create_conn(address, timeout, source_address)

        self._conn_patcher = mock.patch("socket.create_connection", side_effect=_routed_create_connection)
        self._conn_patcher.start()

    def tearDown(self) -> None:
        self._conn_patcher.stop()
        for srv in self.servers_to_close:
            srv.shutdown()
            srv.server_close()
        self.mock_https.shutdown()
        self.mock_https.server_close()
        self.mock_http.shutdown()
        self.mock_http.server_close()

    def _start_proxy(self, **kwargs) -> Tuple[proxy.CompanionProxyServer, int, str]:
        token = kwargs.pop("token", "test-token-1234567890abcdef123456")
        cfg = proxy.ProxyConfig(
            host="127.0.0.1",
            port=0,
            token=token,
            ssl_context=self.client_ssl,
            resolver=kwargs.pop("resolver", lambda _h, _p: [self.MOCK_PUBLIC_IP]),
            quiet=True,
            **kwargs,
        )
        srv = proxy.CompanionProxyServer(("127.0.0.1", 0), cfg)
        self.servers_to_close.append(srv)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        return srv, srv.server_address[1], token

    def _request(
        self,
        port: int,
        method: str,
        path: str,
        headers: Optional[Dict[str, str]] = None,
        body: Optional[bytes] = None,
    ) -> Tuple[int, Dict[str, str], bytes]:
        conn = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
        try:
            conn.request(method, path, body=body, headers=headers or {})
            resp = conn.getresponse()
            data = resp.read()
            resp_headers = {k.lower(): v for k, v in resp.getheaders()}
            return resp.status, resp_headers, data
        finally:
            conn.close()

    # 1. /health endpoint tests
    def test_health_requires_token_and_reports_delegated_providers(self) -> None:
        _, port, token = self._start_proxy(
            api_keys={"gemini": "gm-secret", "openai": "oa-secret"}
        )

        # Missing token -> 401
        status, _, body = self._request(port, "GET", "/health")
        self.assertEqual(status, 401)
        self.assertFalse(json.loads(body)["ok"])

        # Valid token -> 200 + sorted delegated_providers
        status, _, body = self._request(
            port, "GET", "/health", headers={"X-Proxy-Token": token}
        )
        self.assertEqual(status, 200)
        payload = json.loads(body)
        self.assertTrue(payload["ok"])
        self.assertEqual(payload["delegated_providers"], ["gemini", "openai"])

    # 2. Delegated auth mode tests
    def test_delegated_auth_injects_keys_and_strips_client_auth(self) -> None:
        _, port, token = self._start_proxy(
            api_keys={
                "gemini": "PC_GEMINI_KEY",
                "anthropic": "PC_ANTHROPIC_KEY",
                "openai": "PC_OPENAI_KEY",
                "openrouter": "PC_OPENROUTER_KEY",
            }
        )

        cases = [
            (
                f"https://generativelanguage.googleapis.com:{self.mock_https_port}/v1beta/models",
                None,
                "x-goog-api-key",
                "PC_GEMINI_KEY",
            ),
            (
                f"https://api.anthropic.com:{self.mock_https_port}/v1/messages",
                "anthropic",
                "x-api-key",
                "PC_ANTHROPIC_KEY",
            ),
            (
                f"https://api.openai.com:{self.mock_https_port}/v1/chat/completions",
                "openai",
                "authorization",
                "Bearer PC_OPENAI_KEY",
            ),
            (
                f"https://openrouter.ai:{self.mock_https_port}/api/v1/chat/completions",
                None,
                "authorization",
                "Bearer PC_OPENROUTER_KEY",
            ),
        ]

        for target_url, provider_id, expected_hdr, expected_val in cases:
            req_headers = {
                "X-Proxy-Token": token,
                "X-Target-URL": target_url,
                "X-Delegated-Auth": "1",
                # Send decoy client credentials that MUST be discarded.
                "Authorization": "Bearer CLIENT_DECOY_TOKEN",
                "x-api-key": "CLIENT_DECOY_X_API_KEY",
                "x-goog-api-key": "CLIENT_DECOY_GOOG_KEY",
                "anthropic-version": "2023-06-01",
                "Content-Type": "application/json",
            }
            if provider_id:
                req_headers["X-Provider-Id"] = provider_id

            status, _, data = self._request(
                port, "POST", "/proxy", headers=req_headers, body=b'{"hi":1}'
            )
            self.assertEqual(status, 200, msg=data.decode("utf-8", errors="replace"))
            echo = json.loads(data)
            up_hdrs = echo["received_headers"]

            self.assertEqual(up_hdrs.get(expected_hdr), expected_val)
            # Ensure decoy headers did not leak to upstream.
            for auth_h in ("authorization", "x-api-key", "x-goog-api-key"):
                if auth_h != expected_hdr:
                    self.assertNotIn(auth_h, up_hdrs)
                else:
                    self.assertNotIn("CLIENT_DECOY", up_hdrs[auth_h])
            # Proxy control headers must never leak upstream.
            for ctrl_h in ("x-proxy-token", "x-target-url", "x-delegated-auth", "x-provider-id"):
                self.assertNotIn(ctrl_h, up_hdrs)

    def test_explicit_delegated_auth_fails_if_key_missing(self) -> None:
        _, port, token = self._start_proxy(api_keys={})
        status, _, data = self._request(
            port,
            "POST",
            "/proxy",
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/v1/chat/completions",
                "X-Delegated-Auth": "1",
                "Authorization": "Bearer CLIENT_SHOULD_NOT_PASS",
            },
            body=b"{}",
        )
        self.assertEqual(status, 401)
        self.assertEqual(len(self.upstream_state.requests), 0)
        payload = json.loads(data.decode("utf-8"))
        self.assertFalse(payload["ok"])
        self.assertEqual(payload["code"], "delegated_key_missing")
        self.assertEqual(payload["provider"], "openai")
        self.assertEqual(payload["env"], "OPENAI_API_KEY")
        self.assertIn("OPENAI_API_KEY", payload["error"])

    def test_app_style_delegated_request_without_client_key(self) -> None:
        # What HauntChat sends in delegated mode: X-Delegated-Auth + X-Provider-Id, no key.
        _, port, token = self._start_proxy(api_keys={"anthropic": "SERVER_KEY"})
        status, _, _ = self._request(
            port,
            "POST",
            "/proxy",
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.anthropic.com:{self.mock_https_port}/v1/messages",
                "X-Provider-Id": "anthropic",
                "X-Delegated-Auth": "1",
                "anthropic-version": "2023-06-01",
                "Content-Type": "application/json",
            },
            body=b"{}",
        )
        self.assertEqual(status, 200)
        up_hdrs = {k.lower(): v for k, v in self.upstream_state.requests[-1]["headers"].items()}
        self.assertEqual(up_hdrs["x-api-key"], "SERVER_KEY")
        self.assertEqual(up_hdrs["anthropic-version"], "2023-06-01")
        self.assertNotIn("x-delegated-auth", up_hdrs)

    def test_prefer_delegated_overrides_client_key_without_flag(self) -> None:
        _, port, token = self._start_proxy(
            api_keys={"openai": "SERVER_KEY"},
            prefer_delegated=True,
        )
        status, _, data = self._request(
            port,
            "POST",
            "/proxy",
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/v1/chat/completions",
                "Authorization": "Bearer CLIENT_KEY",
            },
            body=b"{}",
        )
        self.assertEqual(status, 200)
        up_hdrs = json.loads(data)["received_headers"]
        self.assertEqual(up_hdrs["authorization"], "Bearer SERVER_KEY")

    # 3. Header pass-through mode + Accept-Encoding: identity
    def test_passthrough_mode_and_forced_identity_encoding(self) -> None:
        _, port, token = self._start_proxy(api_keys={})
        status, _, data = self._request(
            port,
            "POST",
            "/proxy",
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.anthropic.com:{self.mock_https_port}/v1/messages",
                "x-api-key": "PHONE_USER_KEY",
                "anthropic-version": "2023-06-01",
                "Accept-Encoding": "gzip, deflate, br",
                "Content-Type": "application/json",
            },
            body=b'{"messages":[]}',
        )
        self.assertEqual(status, 200)
        up_hdrs = json.loads(data)["received_headers"]
        self.assertEqual(up_hdrs["x-api-key"], "PHONE_USER_KEY")
        self.assertEqual(up_hdrs["anthropic-version"], "2023-06-01")
        self.assertEqual(up_hdrs["accept-encoding"], "identity")
        self.assertNotIn("x-proxy-token", up_hdrs)
        self.assertNotIn("x-target-url", up_hdrs)

    # 4. Strict SSRF blocking tests
    def test_ssrf_blocks_dangerous_targets(self) -> None:
        _, port, token = self._start_proxy(allow_local=False)

        blocked_urls = [
            "http://127.0.0.1:8080/admin",
            "https://127.0.0.1/admin",
            "https://localhost/admin",
            "http://localhost:11434/api/tags",
            "http://169.254.169.254/latest/meta-data/",
            "https://169.254.169.254/latest/meta-data/",
            "http://[::ffff:169.254.169.254]/latest/meta-data/",
            "http://[::ffff:127.0.0.1]/admin",
            "https://user:pass@api.openai.com/v1/chat/completions",
            "https://user@api.openai.com/v1/chat/completions",
            "https://evil.example.com/v1/chat/completions",
            "https://evil-api.openai.com/v1/chat/completions",
            "http://api.openai.com/v1/chat/completions",
            f"http://{self.MOCK_PRIVATE_LAN_IP}:{self.mock_http_port}/api/chat",
            "ftp://api.openai.com/file",
        ]

        for url in blocked_urls:
            status, _, _ = self._request(
                port,
                "POST",
                "/proxy",
                headers={"X-Proxy-Token": token, "X-Target-URL": url},
                body=b"{}",
            )
            self.assertEqual(status, 403, msg=f"Expected 403 for {url}, got {status}")

    def test_allow_local_permits_private_ip_but_still_blocks_metadata_and_loopback(self) -> None:
        _, port, token = self._start_proxy(allow_local=True)

        # LAN private IP allowed over HTTP when --allow-local is set
        lan_url = f"http://{self.MOCK_PRIVATE_LAN_IP}:{self.mock_http_port}/api/chat"
        status, _, data = self._request(
            port,
            "POST",
            "/proxy",
            headers={"X-Proxy-Token": token, "X-Target-URL": lan_url},
            body=b'{"model":"llama3"}',
        )
        self.assertEqual(status, 200)
        self.assertEqual(json.loads(data)["echo_path"], "/api/chat")

        # 169.254.169.254, loopback, and external plaintext HTTP MUST still be blocked!
        still_blocked = [
            "http://169.254.169.254/latest/meta-data/",
            "https://169.254.169.254/latest/meta-data/",
            "http://[::ffff:169.254.169.254]/",
            "http://127.0.0.1:8080/",
            "https://localhost/",
            "http://api.openai.com/v1/chat/completions",
        ]
        for url in still_blocked:
            status, _, _ = self._request(
                port,
                "POST",
                "/proxy",
                headers={"X-Proxy-Token": token, "X-Target-URL": url},
                body=b"{}",
            )
            self.assertEqual(status, 403, msg=f"Expected 403 under --allow-local for {url}")

    def test_ssrf_blocks_dns_rebinding_to_internal_ip(self) -> None:
        for evil_ip in ("127.0.0.1", "169.254.169.254", "10.0.0.1"):
            _, port, token = self._start_proxy(
                resolver=lambda _h, _p, ip=evil_ip: [ip]
            )
            status, _, _ = self._request(
                port,
                "POST",
                "/proxy",
                headers={
                    "X-Proxy-Token": token,
                    "X-Target-URL": "https://api.openai.com/v1/chat/completions",
                },
                body=b"{}",
            )
            self.assertEqual(status, 403, msg=f"DNS rebinding to {evil_ip} must be blocked")

    # 5. HTTP redirect non-follow test
    def test_redirects_are_not_followed(self) -> None:
        _, port, token = self._start_proxy()
        status, hdrs, data = self._request(
            port,
            "POST",
            "/proxy",
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/redirect",
            },
            body=b"{}",
        )
        self.assertEqual(status, 302)
        self.assertEqual(hdrs.get("location"), "http://169.254.169.254/latest/meta-data/")
        self.assertEqual(json.loads(data)["redirected"], True)
        self.assertEqual(len(self.upstream_state.requests), 1)

    # 6. Rate limiting & lockout test
    def test_invalid_token_lockout_and_recovery(self) -> None:
        _, port, token = self._start_proxy(
            max_auth_failures=5,
            lockout_seconds=1.5,
        )

        # First 4 failures -> 401
        for i in range(4):
            status, _, _ = self._request(
                port,
                "POST",
                "/proxy",
                headers={
                    "X-Proxy-Token": f"wrong-{i}",
                    "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/v1/chat",
                },
                body=b"{}",
            )
            self.assertEqual(status, 401)

        # 5th failure triggers lockout -> 429 with Retry-After
        status, hdrs, _ = self._request(
            port,
            "POST",
            "/proxy",
            headers={"X-Proxy-Token": "wrong-5"},
            body=b"{}",
        )
        self.assertEqual(status, 429)
        self.assertIn("retry-after", hdrs)

        # Even a VALID token is rejected while locked out!
        status, _, _ = self._request(
            port, "GET", "/health", headers={"X-Proxy-Token": token}
        )
        self.assertEqual(status, 429)

        # After lockout expires, valid token works again
        time.sleep(1.6)
        status, _, _ = self._request(
            port, "GET", "/health", headers={"X-Proxy-Token": token}
        )
        self.assertEqual(status, 200)

    # 7. SSE streaming uncompressed immediate flush test
    def test_sse_streaming_flushes_chunks_immediately_and_uncompressed(self) -> None:
        _, port, token = self._start_proxy()
        conn = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
        try:
            conn.request(
                "POST",
                "/proxy",
                body=b'{"stream":true}',
                headers={
                    "X-Proxy-Token": token,
                    "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/sse",
                    "Accept-Encoding": "gzip, br",
                },
            )
            resp = conn.getresponse()
            self.assertEqual(resp.status, 200)
            self.assertNotIn("content-encoding", {k.lower() for k, _ in resp.getheaders()})

            # Read chunk 1 BEFORE allowing upstream to send chunk 2!
            # Proves proxy does not buffer until EOF.
            self.assertTrue(self.upstream_state.first_chunk_sent.wait(timeout=3.0))
            chunk1 = resp.read1(4096)
            self.assertIn(b'data: {"delta":"hello"}\n\n', chunk1)

            self.upstream_state.allow_second_chunk.set()
            rest = b""
            while True:
                part = resp.read1(4096)
                if not part:
                    break
                rest += part
            self.assertIn(b'data: {"delta":"world"}\n\n', rest)
            self.assertIn(b"data: [DONE]\n\n", rest)
        finally:
            self.upstream_state.allow_second_chunk.set()
            conn.close()

    # 8. Client abort closes upstream immediately
    def test_client_disconnect_aborts_upstream_stream(self) -> None:
        _, port, token = self._start_proxy()
        conn = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
        conn.request(
            "POST",
            "/proxy",
            body=b'{"stream":true}',
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/sse-slow",
            },
        )
        resp = conn.getresponse()
        self.assertTrue(self.upstream_state.first_chunk_sent.wait(timeout=3.0))
        first = resp.read1(4096)
        self.assertIn(b"data: start", first)

        # Client abruptly closes connection; proxy must close upstream socket promptly.
        resp.close()
        conn.close()
        aborted = self.upstream_state.stream_aborted.wait(timeout=3.0)
        self.assertTrue(aborted, "Upstream stream was not closed after client disconnected")

    # 9. Config loading, CLI args, GET /proxy, and banner smoke test
    def test_cli_config_and_get_proxy(self) -> None:
        cfg_file = os.path.join(self.tmpdir.name, "proxy_cfg.json")
        with open(cfg_file, "w", encoding="utf-8") as fh:
            json.dump(
                {
                    "port": 9999,
                    "allow_local": True,
                    "allowed_hosts": ["custom.llm.example"],
                    "api_keys": {"openai": "CFG_OPENAI_KEY"},
                },
                fh,
            )

        with mock.patch.dict(os.environ, {"GEMINI_API_KEY": "ENV_GEMINI_KEY"}, clear=True):
            cfg = proxy.load_config(
                [
                    "--config",
                    cfg_file,
                    "--pin",
                    "847291",
                    "--allow-host",
                    "extra.ai.example",
                ]
            )
        self.assertEqual(cfg.port, 9999)
        self.assertEqual(cfg.token, "847291")
        self.assertTrue(cfg.allow_local)
        self.assertIn("custom.llm.example", cfg.allowed_hosts)
        self.assertIn("extra.ai.example", cfg.allowed_hosts)
        self.assertEqual(cfg.api_keys.get("openai"), "CFG_OPENAI_KEY")
        self.assertEqual(cfg.api_keys.get("gemini"), "ENV_GEMINI_KEY")

        # Default random token length is 32
        self.assertEqual(len(proxy.generate_token()), 32)

        # GET /proxy works for upstream model list endpoints
        _, port, token = self._start_proxy(api_keys={"openai": "KEY123"})
        status, _, data = self._request(
            port,
            "GET",
            "/proxy",
            headers={
                "X-Proxy-Token": token,
                "X-Target-URL": f"https://api.openai.com:{self.mock_https_port}/v1/models",
            },
        )
        self.assertEqual(status, 200)
        echo = json.loads(data)
        self.assertEqual(echo["echo_method"], "GET")
        self.assertEqual(echo["echo_path"], "/v1/models")
        self.assertEqual(echo["received_headers"]["authorization"], "Bearer KEY123")


if __name__ == "__main__":
    unittest.main(verbosity=2)
