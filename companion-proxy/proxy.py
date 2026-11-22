#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Companion HTTP-to-HTTPS relay proxy for HauntChat.

Zero external dependencies (Python 3 standard library only).
Relays requests from legacy Android devices (API 9-19) over LAN HTTP to modern
AI API endpoints over TLS 1.2/1.3, with uncompressed SSE streaming, delegated
authentication, strict SSRF protection, and token rate limiting.
"""

from __future__ import annotations

import argparse
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import ipaddress
import json
import os
import secrets
import select
import socket
import ssl
import sys
import threading
import time
import urllib.parse
from dataclasses import dataclass, field
from typing import Callable, Dict, Iterable, List, Optional, Sequence, Set, Tuple


DEFAULT_PORT = 8787
DEFAULT_HOST = "0.0.0.0"
DEFAULT_CONNECT_TIMEOUT = 15.0
DEFAULT_READ_TIMEOUT = 120.0
DEFAULT_MAX_AUTH_FAILURES = 5
DEFAULT_RATE_LIMIT_WINDOW = 60.0
DEFAULT_LOCKOUT_SECONDS = 60.0
STREAM_CHUNK_SIZE = 4096
MAX_REQUEST_BODY_BYTES = 32 * 1024 * 1024  # 32 MiB

DEFAULT_ALLOWED_HOSTS: Tuple[str, ...] = (
    "generativelanguage.googleapis.com",
    "api.openai.com",
    "api.anthropic.com",
    "openrouter.ai",
    "api.groq.com",
    "api.mistral.ai",
    "api.deepseek.com",
    "api.x.ai",
    "api.together.xyz",
    "api.perplexity.ai",
)

# Provider specification: (env_vars, auth_header_name, value_prefix)
PROVIDER_SPECS: Dict[str, Tuple[Tuple[str, ...], str, str]] = {
    "gemini": (("GEMINI_API_KEY", "GOOGLE_API_KEY"), "x-goog-api-key", ""),
    "anthropic": (("ANTHROPIC_API_KEY",), "x-api-key", ""),
    "openai": (("OPENAI_API_KEY",), "Authorization", "Bearer "),
    "openrouter": (("OPENROUTER_API_KEY",), "Authorization", "Bearer "),
    "groq": (("GROQ_API_KEY",), "Authorization", "Bearer "),
    "mistral": (("MISTRAL_API_KEY",), "Authorization", "Bearer "),
    "deepseek": (("DEEPSEEK_API_KEY",), "Authorization", "Bearer "),
    "xai": (("XAI_API_KEY",), "Authorization", "Bearer "),
    "together": (("TOGETHER_API_KEY",), "Authorization", "Bearer "),
    "perplexity": (("PERPLEXITY_API_KEY",), "Authorization", "Bearer "),
    "openai_compat": (("OPENAI_COMPAT_API_KEY", "OPENAI_API_KEY"), "Authorization", "Bearer "),
}

PROVIDER_ALIASES: Dict[str, str] = {
    "claude": "anthropic",
    "google": "gemini",
}

HOST_TO_PROVIDER: Dict[str, str] = {
    "generativelanguage.googleapis.com": "gemini",
    "api.anthropic.com": "anthropic",
    "api.openai.com": "openai",
    "openrouter.ai": "openrouter",
    "api.groq.com": "groq",
    "api.mistral.ai": "mistral",
    "api.deepseek.com": "deepseek",
    "api.x.ai": "xai",
    "api.together.xyz": "together",
    "api.perplexity.ai": "perplexity",
}

LOCALHOST_NAMES: Set[str] = {
    "localhost",
    "localhost.localdomain",
    "ip6-localhost",
    "ip6-loopback",
}

HOP_BY_HOP_HEADERS: Set[str] = {
    "connection",
    "keep-alive",
    "proxy-authenticate",
    "proxy-authorization",
    "te",
    "trailers",
    "transfer-encoding",
    "upgrade",
}

PROXY_CONTROL_HEADERS: Set[str] = {
    "x-proxy-token",
    "x-target-url",
    "x-delegated-auth",
    "x-provider-id",
    "x-target-method",
}

CLIENT_AUTH_HEADERS: Set[str] = {
    "authorization",
    "x-api-key",
    "x-goog-api-key",
    "api-key",
    "proxy-authorization",
}

ALLOWED_UPSTREAM_METHODS: Set[str] = {"GET", "POST", "PUT", "PATCH", "DELETE"}

LAN_PRIVATE_NETWORKS: Tuple[ipaddress.IPv4Network | ipaddress.IPv6Network, ...] = (
    ipaddress.ip_network("10.0.0.0/8"),
    ipaddress.ip_network("172.16.0.0/12"),
    ipaddress.ip_network("192.168.0.0/16"),
    ipaddress.ip_network("fc00::/7"),
)

# Unambiguous alphanumeric alphabet (omits 0/O, 1/l/I) for readable device entry.
TOKEN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"


class SsrfError(Exception):
    """Raised when a target URL violates SSRF security rules."""

    def __init__(self, status_code: int, message: str, extra: Optional[Dict[str, str]] = None) -> None:
        super().__init__(message)
        self.status_code = status_code
        self.message = message
        # Machine-readable fields (e.g. {"code": "delegated_key_missing"}) added to the JSON reply.
        self.extra: Dict[str, str] = dict(extra) if extra else {}

    def to_json(self) -> Dict[str, object]:
        body: Dict[str, object] = {"ok": False, "error": self.message}
        body.update(self.extra)
        return body


@dataclass
class ValidatedTarget:
    """Result of validating and resolving an upstream X-Target-URL."""

    scheme: str
    hostname: str
    port: int
    path_and_query: str
    resolved_ip: Optional[str]
    is_local_ip: bool


@dataclass
class ProxyConfig:
    """Runtime configuration for the companion proxy."""

    host: str = DEFAULT_HOST
    port: int = DEFAULT_PORT
    token: str = ""
    allow_local: bool = False
    prefer_delegated: bool = False
    allowed_hosts: Set[str] = field(default_factory=lambda: set(DEFAULT_ALLOWED_HOSTS))
    api_keys: Dict[str, str] = field(default_factory=dict)
    connect_timeout: float = DEFAULT_CONNECT_TIMEOUT
    read_timeout: float = DEFAULT_READ_TIMEOUT
    max_auth_failures: int = DEFAULT_MAX_AUTH_FAILURES
    rate_limit_window: float = DEFAULT_RATE_LIMIT_WINDOW
    lockout_seconds: float = DEFAULT_LOCKOUT_SECONDS
    ca_file: Optional[str] = None
    ssl_context: Optional[ssl.SSLContext] = None
    resolver: Optional[Callable[[str, int], List[str]]] = None
    quiet: bool = False


class AuthRateLimiter:
    """Thread-safe per-IP rate limiter and temporary lockout tracker."""

    def __init__(
        self,
        max_failures: int = DEFAULT_MAX_AUTH_FAILURES,
        window_seconds: float = DEFAULT_RATE_LIMIT_WINDOW,
        lockout_seconds: float = DEFAULT_LOCKOUT_SECONDS,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self._max_failures = max(1, max_failures)
        self._window_seconds = max(1.0, window_seconds)
        self._lockout_seconds = max(1.0, lockout_seconds)
        self._clock = clock
        self._lock = threading.Lock()
        self._failures: Dict[str, List[float]] = {}
        self._locked_until: Dict[str, float] = {}

    def check_locked(self, client_ip: str) -> Optional[int]:
        """Return remaining lockout seconds if IP is locked out, else None."""
        now = self._clock()
        with self._lock:
            until = self._locked_until.get(client_ip)
            if until is None:
                return None
            if now >= until:
                del self._locked_until[client_ip]
                self._failures.pop(client_ip, None)
                return None
            return max(1, int(until - now + 0.999))

    def record_failure(self, client_ip: str) -> Optional[int]:
        """Record an authentication failure; return lockout seconds if triggered."""
        now = self._clock()
        with self._lock:
            cutoff = now - self._window_seconds
            history = [ts for ts in self._failures.get(client_ip, []) if ts >= cutoff]
            history.append(now)
            if len(history) >= self._max_failures:
                self._failures.pop(client_ip, None)
                self._locked_until[client_ip] = now + self._lockout_seconds
                return max(1, int(self._lockout_seconds + 0.999))
            self._failures[client_ip] = history
            return None

    def record_success(self, client_ip: str) -> None:
        """Clear failure history after a successful authentication."""
        with self._lock:
            self._failures.pop(client_ip, None)
            self._locked_until.pop(client_ip, None)


def generate_token(length: int = 32) -> str:
    """Generate a cryptographically random alphanumeric token."""
    return "".join(secrets.choice(TOKEN_ALPHABET) for _ in range(length))


def _unwrap_ip(ip_obj: ipaddress.IPv4Address | ipaddress.IPv6Address) -> ipaddress.IPv4Address | ipaddress.IPv6Address:
    """Unwrap IPv4-mapped IPv6 addresses (e.g. ::ffff:127.0.0.1) so IPv4 checks apply."""
    if isinstance(ip_obj, ipaddress.IPv6Address) and ip_obj.ipv4_mapped is not None:
        return ip_obj.ipv4_mapped
    return ip_obj


def _is_always_blocked_ip(ip_obj: ipaddress.IPv4Address | ipaddress.IPv6Address) -> bool:
    """Return True if the IP is loopback, link-local (169.254/16), multicast, unspecified, or reserved."""
    ip = _unwrap_ip(ip_obj)
    return (
        ip.is_loopback
        or ip.is_link_local
        or ip.is_multicast
        or ip.is_unspecified
        or ip.is_reserved
    )


def _is_lan_private_ip(ip_obj: ipaddress.IPv4Address | ipaddress.IPv6Address) -> bool:
    """Return True only for RFC1918 IPv4 or ULA IPv6 addresses (never loopback/link-local)."""
    ip = _unwrap_ip(ip_obj)
    if _is_always_blocked_ip(ip):
        return False
    return any(ip in net for net in LAN_PRIVATE_NETWORKS)


def _default_resolve_host(hostname: str, port: int) -> List[str]:
    """Resolve hostname to unique IP strings via socket.getaddrinfo."""
    infos = socket.getaddrinfo(hostname, port, type=socket.SOCK_STREAM)
    ips: List[str] = []
    for info in infos:
        sockaddr = info[4]
        if sockaddr:
            addr = sockaddr[0].split("%", 1)[0]
            if addr not in ips:
                ips.append(addr)
    return ips


def validate_target_url(
    target_url: str,
    allowed_hosts: Set[str],
    allow_local: bool = False,
    resolver: Optional[Callable[[str, int], List[str]]] = None,
) -> ValidatedTarget:
    """Validate X-Target-URL against strict SSRF rules and resolve its IP."""
    if not target_url or not isinstance(target_url, str):
        raise SsrfError(400, "Missing X-Target-URL header")

    if any(ch.isspace() or ord(ch) < 32 or ord(ch) == 127 for ch in target_url):
        raise SsrfError(400, "Invalid characters in X-Target-URL")

    try:
        parsed = urllib.parse.urlparse(target_url)
    except ValueError as exc:
        raise SsrfError(400, f"Malformed X-Target-URL: {exc}") from exc

    scheme = (parsed.scheme or "").lower()
    if scheme not in ("http", "https"):
        raise SsrfError(403, f"Disallowed URL scheme: '{scheme or '<empty>'}'")

    if parsed.username is not None or parsed.password is not None or "@" in parsed.netloc:
        raise SsrfError(403, "Credentials (user@host) are forbidden in X-Target-URL")

    try:
        port = parsed.port
    except ValueError as exc:
        raise SsrfError(400, f"Invalid port in X-Target-URL: {exc}") from exc

    hostname = (parsed.hostname or "").lower()
    if not hostname:
        raise SsrfError(400, "Missing hostname in X-Target-URL")

    if hostname.endswith(".") or "%" in hostname:
        raise SsrfError(403, "Invalid hostname format in X-Target-URL")

    if hostname in LOCALHOST_NAMES or hostname.endswith(".localhost"):
        raise SsrfError(403, f"Loopback host '{hostname}' is blocked by SSRF policy")

    if port is None:
        port = 443 if scheme == "https" else 80

    path = parsed.path or "/"
    if not path.startswith("/"):
        path = "/" + path
    path_and_query = f"{path}?{parsed.query}" if parsed.query else path

    # Check if hostname is an IP literal.
    ip_literal: Optional[ipaddress.IPv4Address | ipaddress.IPv6Address] = None
    try:
        ip_literal = ipaddress.ip_address(hostname)
    except ValueError:
        ip_literal = None

    normalized_allowed = {h.lower() for h in allowed_hosts}

    if ip_literal is not None:
        if _is_always_blocked_ip(ip_literal):
            raise SsrfError(403, f"Blocked IP target '{hostname}' (loopback/link-local/reserved)")

        if _is_lan_private_ip(ip_literal):
            if not allow_local:
                raise SsrfError(
                    403,
                    f"Private IP target '{hostname}' is blocked (start with --allow-local to allow LAN targets)",
                )
            return ValidatedTarget(
                scheme=scheme,
                hostname=hostname,
                port=port,
                path_and_query=path_and_query,
                resolved_ip=str(_unwrap_ip(ip_literal)),
                is_local_ip=True,
            )

        # Public IP literal: only allow if explicitly added to allowed_hosts and scheme is https.
        if hostname in normalized_allowed:
            if scheme != "https":
                raise SsrfError(403, "Only https:// is allowed for external targets")
            return ValidatedTarget(
                scheme=scheme,
                hostname=hostname,
                port=port,
                path_and_query=path_and_query,
                resolved_ip=str(_unwrap_ip(ip_literal)),
                is_local_ip=False,
            )

        raise SsrfError(403, f"IP literal '{hostname}' is not in allowed hosts")

    # Domain hostname branch: exact match + https only + DNS resolution SSRF check.
    if hostname not in normalized_allowed:
        raise SsrfError(403, f"Host '{hostname}' is not in allowed domains")

    if scheme != "https":
        raise SsrfError(403, f"Plaintext http:// is forbidden for external host '{hostname}'")

    resolve_fn = resolver or _default_resolve_host
    try:
        resolved_ips = resolve_fn(hostname, port)
    except OSError as exc:
        raise SsrfError(502, f"DNS resolution failed for '{hostname}': {exc}") from exc

    if not resolved_ips:
        raise SsrfError(502, f"DNS resolution returned no addresses for '{hostname}'")

    validated_ips: List[str] = []
    for raw_ip in resolved_ips:
        try:
            addr = ipaddress.ip_address(raw_ip)
        except ValueError as exc:
            raise SsrfError(502, f"Invalid resolved IP '{raw_ip}' for '{hostname}'") from exc
        if _is_always_blocked_ip(addr) or _is_lan_private_ip(addr):
            raise SsrfError(
                403,
                f"Resolved IP '{raw_ip}' for '{hostname}' is blocked by SSRF policy",
            )
        validated_ips.append(str(_unwrap_ip(addr)))

    return ValidatedTarget(
        scheme=scheme,
        hostname=hostname,
        port=port,
        path_and_query=path_and_query,
        resolved_ip=validated_ips[0],
        is_local_ip=False,
    )


def resolve_provider_id(explicit_provider: Optional[str], hostname: str) -> Optional[str]:
    """Resolve canonical provider ID from X-Provider-Id or target hostname."""
    if explicit_provider:
        pid = explicit_provider.strip().lower()
        if pid in PROVIDER_ALIASES:
            pid = PROVIDER_ALIASES[pid]
        if pid in PROVIDER_SPECS:
            return pid

    host = hostname.lower()
    if host in HOST_TO_PROVIDER:
        return HOST_TO_PROVIDER[host]
    if "generativelanguage" in host:
        return "gemini"
    if "anthropic" in host:
        return "anthropic"
    if "openrouter" in host:
        return "openrouter"
    if "openai" in host:
        return "openai"
    if "groq" in host:
        return "groq"
    return None


def collect_api_keys(config_keys: Optional[Dict[str, str]] = None) -> Dict[str, str]:
    """Collect delegated API keys from config file and environment variables (env wins)."""
    keys: Dict[str, str] = {}
    if config_keys:
        for raw_pid, val in config_keys.items():
            pid = PROVIDER_ALIASES.get(raw_pid.strip().lower(), raw_pid.strip().lower())
            if val and isinstance(val, str) and val.strip():
                keys[pid] = val.strip()

    for pid, (env_names, _, _) in PROVIDER_SPECS.items():
        for env_name in env_names:
            val = os.environ.get(env_name, "").strip()
            if val:
                keys[pid] = val
                break
    return keys


def build_upstream_headers(
    incoming_headers: Iterable[Tuple[str, str]],
    target: ValidatedTarget,
    config: ProxyConfig,
    content_length: int,
) -> Tuple[Dict[str, str], bool]:
    """Build upstream HTTP headers for either delegated auth or pass-through mode.

    Returns (headers_dict, used_delegated_auth).
    Raises SsrfError(401, ...) if X-Delegated-Auth: 1 is requested without a matching key.
    """
    raw_headers: List[Tuple[str, str]] = list(incoming_headers)
    lower_map: Dict[str, str] = {}
    for k, v in raw_headers:
        lower_map[k.lower()] = v

    explicit_delegated = lower_map.get("x-delegated-auth", "").strip().lower() in (
        "1",
        "true",
        "yes",
        "on",
    )
    provider_id = resolve_provider_id(lower_map.get("x-provider-id"), target.hostname)
    delegated_key = config.api_keys.get(provider_id) if provider_id else None

    has_client_auth = any(k.lower() in CLIENT_AUTH_HEADERS and v.strip() for k, v in raw_headers)

    if explicit_delegated:
        if not provider_id or not delegated_key:
            env_name = PROVIDER_SPECS[provider_id][0][0] if provider_id else ""
            hint = f" Set {env_name} on the PC and restart companion-proxy." if env_name else ""
            raise SsrfError(
                401,
                "Delegated auth requested but no API key is configured on the PC for provider "
                f"'{provider_id or 'unknown'}'.{hint}",
                {"code": "delegated_key_missing", "provider": provider_id or "unknown", "env": env_name},
            )
        use_delegated = True
    elif config.prefer_delegated and delegated_key:
        use_delegated = True
    elif delegated_key and not has_client_auth:
        use_delegated = True
    else:
        use_delegated = False

    upstream_headers: Dict[str, str] = {}
    for key, val in raw_headers:
        lk = key.lower()
        if lk in HOP_BY_HOP_HEADERS or lk in PROXY_CONTROL_HEADERS:
            continue
        if lk in ("host", "accept-encoding", "content-length"):
            continue
        if use_delegated and lk in CLIENT_AUTH_HEADERS:
            continue
        upstream_headers[key] = val

    # Force uncompressed upstream transfer and clean close semantics.
    upstream_headers["Accept-Encoding"] = "identity"
    upstream_headers["Connection"] = "close"

    default_port = 443 if target.scheme == "https" else 80
    upstream_headers["Host"] = (
        target.hostname if target.port == default_port else f"{target.hostname}:{target.port}"
    )

    if content_length > 0:
        upstream_headers["Content-Length"] = str(content_length)

    if use_delegated and provider_id and delegated_key:
        _, auth_header, prefix = PROVIDER_SPECS[provider_id]
        upstream_headers[auth_header] = f"{prefix}{delegated_key}"

    return upstream_headers, use_delegated


def build_ssl_context(ca_file: Optional[str] = None) -> ssl.SSLContext:
    """Create a strict TLS 1.2+ client SSLContext with hostname verification."""
    ctx = ssl.create_default_context(cafile=ca_file)
    ctx.check_hostname = True
    ctx.verify_mode = ssl.CERT_REQUIRED
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    return ctx


class PinnedHTTPConnection(http.client.HTTPConnection):
    """HTTPConnection connecting directly to a pre-validated IP."""

    def __init__(
        self,
        host: str,
        port: Optional[int] = None,
        resolved_ip: Optional[str] = None,
        timeout: Optional[float] = None,
    ) -> None:
        super().__init__(host, port=port, timeout=timeout)
        self._resolved_ip = resolved_ip

    def connect(self) -> None:
        dial_host = self._resolved_ip or self.host
        self.sock = socket.create_connection((dial_host, self.port), self.timeout, self.source_address)


class PinnedHTTPSConnection(http.client.HTTPSConnection):
    """HTTPSConnection connecting to a pre-validated IP while keeping SNI/cert host check."""

    def __init__(
        self,
        host: str,
        port: Optional[int] = None,
        resolved_ip: Optional[str] = None,
        timeout: Optional[float] = None,
        context: Optional[ssl.SSLContext] = None,
    ) -> None:
        super().__init__(host, port=port, timeout=timeout, context=context)
        self._resolved_ip = resolved_ip

    def connect(self) -> None:
        dial_host = self._resolved_ip or self.host
        sock = socket.create_connection((dial_host, self.port), self.timeout, self.source_address)
        try:
            self.sock = self._context.wrap_socket(sock, server_hostname=self.host)
        except Exception:
            try:
                sock.close()
            except OSError:
                pass
            raise


def _close_upstream_connection(
    conn: Optional[http.client.HTTPConnection],
    sock: Optional[socket.socket] = None,
    resp: Optional[http.client.HTTPResponse] = None,
) -> None:
    """Safely close upstream HTTPResponse, socket, and HTTPConnection immediately."""
    target_sock = sock or (getattr(conn, "sock", None) if conn is not None else None)
    if target_sock is not None:
        try:
            target_sock.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        try:
            target_sock.close()
        except OSError:
            pass
    if resp is not None:
        try:
            resp.close()
        except OSError:
            pass
    if conn is not None:
        try:
            conn.close()
        except OSError:
            pass


class CompanionProxyServer(ThreadingHTTPServer):
    """Threaded HTTP server holding proxy configuration and rate limiter."""

    daemon_threads = True
    allow_reuse_address = True

    def __init__(
        self,
        server_address: Tuple[str, int],
        config: ProxyConfig,
    ) -> None:
        self.config = config
        self.rate_limiter = AuthRateLimiter(
            max_failures=config.max_auth_failures,
            window_seconds=config.rate_limit_window,
            lockout_seconds=config.lockout_seconds,
        )
        self.ssl_context = config.ssl_context or build_ssl_context(config.ca_file)
        super().__init__(server_address, CompanionProxyHandler)


class CompanionProxyHandler(BaseHTTPRequestHandler):
    """HTTP/1.1 request handler for /health and /proxy."""

    protocol_version = "HTTP/1.1"
    server: CompanionProxyServer  # type: ignore[assignment]

    def log_message(self, format: str, *args: object) -> None:
        if self.server.config.quiet:
            return
        super().log_message(format, *args)

    def _client_ip(self) -> str:
        return self.client_address[0] if self.client_address else "unknown"

    def _drain_small_unread_body(self) -> None:
        """Drain small unread request bodies before closing so Windows TCP does not RST."""
        if getattr(self, "_body_consumed", False):
            return
        self._body_consumed = True
        raw_cl = self.headers.get("Content-Length")
        if raw_cl is None:
            return
        try:
            length = int(raw_cl)
        except ValueError:
            return
        if 0 < length <= 65536:
            try:
                self.rfile.read(length)
            except OSError:
                pass

    def _send_json(
        self,
        status_code: int,
        payload: Dict[str, object],
        extra_headers: Optional[Dict[str, str]] = None,
    ) -> None:
        self._drain_small_unread_body()
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        if extra_headers:
            for k, v in extra_headers.items():
                self.send_header(k, v)
        self.end_headers()
        self.close_connection = True
        try:
            self.wfile.write(body)
            self.wfile.flush()
        except OSError:
            pass

    def _authenticate(self) -> bool:
        """Validate X-Proxy-Token with per-IP lockout on repeated failures."""
        client_ip = self._client_ip()
        limiter = self.server.rate_limiter

        locked_for = limiter.check_locked(client_ip)
        if locked_for is not None:
            self._send_json(
                429,
                {
                    "ok": False,
                    "error": "Too many invalid token attempts. Temporarily locked out.",
                    "retry_after": locked_for,
                },
                extra_headers={"Retry-After": str(locked_for)},
            )
            return False

        provided = self.headers.get("X-Proxy-Token")
        expected = self.server.config.token
        if provided is None or not secrets.compare_digest(provided, expected):
            triggered_lockout = limiter.record_failure(client_ip)
            if triggered_lockout is not None:
                self._send_json(
                    429,
                    {
                        "ok": False,
                        "error": "Too many invalid token attempts. Locked out.",
                        "retry_after": triggered_lockout,
                    },
                    extra_headers={"Retry-After": str(triggered_lockout)},
                )
            else:
                self._send_json(
                    401,
                    {"ok": False, "error": "Invalid or missing X-Proxy-Token"},
                )
            return False

        limiter.record_success(client_ip)
        return True

    def _read_request_body(self) -> Optional[bytes]:
        self._body_consumed = True
        raw_cl = self.headers.get("Content-Length")
        if raw_cl is None:
            return b""
        try:
            length = int(raw_cl)
        except ValueError:
            self._send_json(400, {"ok": False, "error": "Invalid Content-Length"})
            return None
        if length < 0 or length > MAX_REQUEST_BODY_BYTES:
            self._send_json(413, {"ok": False, "error": "Request body too large"})
            return None
        if length == 0:
            return b""
        data = self.rfile.read(length)
        if len(data) != length:
            self._send_json(400, {"ok": False, "error": "Incomplete request body"})
            return None
        return data

    def _handle_health(self) -> None:
        if not self._authenticate():
            return
        cfg = self.server.config
        self._send_json(
            200,
            {
                "ok": True,
                "delegated_providers": sorted(cfg.api_keys.keys()),
                "allow_local": cfg.allow_local,
                "prefer_delegated": cfg.prefer_delegated,
                "allowed_hosts": sorted(cfg.allowed_hosts),
            },
        )

    def _start_disconnect_watcher(
        self,
        upstream_conn: http.client.HTTPConnection,
        upstream_sock: Optional[socket.socket],
        stop_event: threading.Event,
    ) -> threading.Thread:
        """Watch downstream socket and close upstream immediately if client disconnects."""
        client_sock = self.connection

        def _abort_upstream() -> None:
            # Only shutdown/close socket from watcher; avoid mutating upstream_resp.fp
            # concurrently with read1() on the handler thread.
            _close_upstream_connection(upstream_conn, upstream_sock, None)

        def _watch() -> None:
            while not stop_event.is_set():
                try:
                    readable, _, errored = select.select([client_sock], [], [client_sock], 0.2)
                except (OSError, ValueError):
                    _abort_upstream()
                    return

                if errored:
                    _abort_upstream()
                    return

                if readable:
                    try:
                        peek = client_sock.recv(1, socket.MSG_PEEK)
                        if peek == b"":
                            _abort_upstream()
                            return
                    except (OSError, ValueError):
                        _abort_upstream()
                        return

        thread = threading.Thread(target=_watch, daemon=True)
        thread.start()
        return thread

    def _handle_proxy(self, default_method: str) -> None:
        if not self._authenticate():
            return

        cfg = self.server.config
        target_url = self.headers.get("X-Target-URL", "")
        try:
            target = validate_target_url(
                target_url=target_url,
                allowed_hosts=cfg.allowed_hosts,
                allow_local=cfg.allow_local,
                resolver=cfg.resolver,
            )
        except SsrfError as exc:
            self._send_json(exc.status_code, exc.to_json())
            return

        method = self.headers.get("X-Target-Method", default_method).strip().upper()
        if method not in ALLOWED_UPSTREAM_METHODS:
            self._send_json(405, {"ok": False, "error": f"Unsupported target method '{method}'"})
            return

        body = self._read_request_body()
        if body is None:
            return

        try:
            upstream_headers, _ = build_upstream_headers(
                incoming_headers=self.headers.items(),
                target=target,
                config=cfg,
                content_length=len(body),
            )
        except SsrfError as exc:
            self._send_json(exc.status_code, exc.to_json())
            return

        upstream_conn: Optional[http.client.HTTPConnection] = None
        upstream_sock: Optional[socket.socket] = None
        stop_event = threading.Event()
        watcher: Optional[threading.Thread] = None

        try:
            if target.scheme == "https":
                upstream_conn = PinnedHTTPSConnection(
                    host=target.hostname,
                    port=target.port,
                    resolved_ip=target.resolved_ip,
                    timeout=cfg.connect_timeout,
                    context=self.server.ssl_context,
                )
            else:
                upstream_conn = PinnedHTTPConnection(
                    host=target.hostname,
                    port=target.port,
                    resolved_ip=target.resolved_ip,
                    timeout=cfg.connect_timeout,
                )

            upstream_conn.connect()
            upstream_sock = upstream_conn.sock
            if upstream_sock is not None:
                upstream_sock.settimeout(cfg.read_timeout)

            watcher = self._start_disconnect_watcher(
                upstream_conn, upstream_sock, stop_event
            )

            upstream_conn.request(
                method=method,
                url=target.path_and_query,
                body=body if len(body) > 0 else None,
                headers=upstream_headers,
            )
            upstream_resp = upstream_conn.getresponse()
        except ssl.SSLError as exc:
            stop_event.set()
            _close_upstream_connection(upstream_conn, upstream_sock, None)
            self._send_json(502, {"ok": False, "error": f"Upstream TLS error: {exc}"})
            return
        except (OSError, http.client.HTTPException) as exc:
            stop_event.set()
            _close_upstream_connection(upstream_conn, upstream_sock, None)
            self._send_json(502, {"ok": False, "error": f"Upstream connection error: {exc}"})
            return

        try:
            self._relay_response(upstream_resp, upstream_conn, upstream_sock)
        finally:
            stop_event.set()
            _close_upstream_connection(upstream_conn, upstream_sock, upstream_resp)
            if watcher is not None:
                watcher.join(timeout=0.5)

    def _relay_response(
        self,
        upstream_resp: http.client.HTTPResponse,
        upstream_conn: http.client.HTTPConnection,
        upstream_sock: Optional[socket.socket] = None,
    ) -> None:
        """Relay upstream status, headers, and unbuffered body chunks to the client."""
        raw_cl = upstream_resp.getheader("Content-Length")
        is_chunked_upstream = bool(upstream_resp.chunked)
        content_length: Optional[int] = None
        if not is_chunked_upstream and raw_cl is not None:
            try:
                content_length = int(raw_cl)
            except ValueError:
                content_length = None

        use_chunked_downstream = (
            content_length is None and self.request_version == "HTTP/1.1"
        )

        self.send_response(upstream_resp.status, upstream_resp.reason)
        for key, val in upstream_resp.getheaders():
            lk = key.lower()
            if lk in HOP_BY_HOP_HEADERS or lk == "content-length":
                continue
            self.send_header(key, val)

        if content_length is not None:
            self.send_header("Content-Length", str(content_length))
        elif use_chunked_downstream:
            self.send_header("Transfer-Encoding", "chunked")

        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True

        try:
            while True:
                chunk = upstream_resp.read1(STREAM_CHUNK_SIZE)
                if not chunk:
                    break
                if use_chunked_downstream:
                    frame = f"{len(chunk):x}\r\n".encode("ascii") + chunk + b"\r\n"
                    self.wfile.write(frame)
                else:
                    self.wfile.write(chunk)
                self.wfile.flush()

            if use_chunked_downstream:
                self.wfile.write(b"0\r\n\r\n")
                self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, OSError):
            _close_upstream_connection(upstream_conn, upstream_sock, upstream_resp)
        except (http.client.HTTPException, ValueError, AttributeError):
            _close_upstream_connection(upstream_conn, upstream_sock, upstream_resp)

    def do_GET(self) -> None:
        path = urllib.parse.urlparse(self.path).path
        if path == "/health":
            self._handle_health()
        elif path == "/proxy":
            self._handle_proxy("GET")
        else:
            self._send_json(404, {"ok": False, "error": "Not found"})

    def do_POST(self) -> None:
        path = urllib.parse.urlparse(self.path).path
        if path == "/proxy":
            self._handle_proxy("POST")
        else:
            self._send_json(404, {"ok": False, "error": "Not found"})

    def do_PUT(self) -> None:
        if urllib.parse.urlparse(self.path).path == "/proxy":
            self._handle_proxy("PUT")
        else:
            self._send_json(404, {"ok": False, "error": "Not found"})

    def do_PATCH(self) -> None:
        if urllib.parse.urlparse(self.path).path == "/proxy":
            self._handle_proxy("PATCH")
        else:
            self._send_json(404, {"ok": False, "error": "Not found"})

    def do_DELETE(self) -> None:
        if urllib.parse.urlparse(self.path).path == "/proxy":
            self._handle_proxy("DELETE")
        else:
            self._send_json(404, {"ok": False, "error": "Not found"})


def detect_lan_ips() -> List[str]:
    """Best-effort detection of the host machine's non-loopback IPv4 LAN addresses."""
    ips: List[str] = []

    # Primary outbound interface check (UDP connect sends no network packets).
    for probe_ip in ("8.8.8.8", "192.168.0.1", "10.0.0.1"):
        sock = None
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.settimeout(0.2)
            sock.connect((probe_ip, 80))
            ip = sock.getsockname()[0]
            if ip and not ip.startswith("127.") and not ip.startswith("169.254.") and ip not in ips:
                ips.append(ip)
        except OSError:
            pass
        finally:
            if sock is not None:
                try:
                    sock.close()
                except OSError:
                    pass

    try:
        _, _, host_ips = socket.gethostbyname_ex(socket.gethostname())
        for ip in host_ips:
            if not ip.startswith("127.") and not ip.startswith("169.254.") and ip not in ips:
                ips.append(ip)
    except OSError:
        pass

    return ips


def _parse_bool_env(name: str, default: bool = False) -> bool:
    val = os.environ.get(name, "").strip().lower()
    if not val:
        return default
    return val in ("1", "true", "yes", "on")


def load_config(argv: Optional[Sequence[str]] = None) -> ProxyConfig:
    """Build ProxyConfig from CLI arguments, environment variables, and optional JSON config."""
    parser = argparse.ArgumentParser(
        description="HauntChat Companion Relay Proxy (Python 3 stdlib only)"
    )
    parser.add_argument("--host", default=None, help=f"Bind address (default: {DEFAULT_HOST})")
    parser.add_argument("--port", type=int, default=None, help=f"Listen port (default: {DEFAULT_PORT})")
    parser.add_argument("--token", default=None, help="Explicit proxy auth token (X-Proxy-Token)")
    parser.add_argument("--pin", default=None, help="Short PIN / passcode to use as proxy token")
    parser.add_argument("--config", default=None, help="Path to JSON configuration file")
    parser.add_argument(
        "--allow-local",
        action="store_true",
        default=None,
        help="Allow HTTP/HTTPS requests to LAN private IP targets (still blocks 169.254.169.254 & loopback)",
    )
    parser.add_argument(
        "--allow-host",
        action="append",
        default=[],
        help="Add an extra allowed HTTPS domain (repeatable or comma-separated)",
    )
    parser.add_argument(
        "--prefer-delegated",
        action="store_true",
        default=None,
        help="Always use proxy-side API keys when configured, overriding client auth headers",
    )
    parser.add_argument("--ca-file", default=None, help="Custom CA bundle PEM file for upstream TLS")
    parser.add_argument(
        "--rate-limit-attempts",
        type=int,
        default=None,
        help=f"Failed token attempts before lockout (default: {DEFAULT_MAX_AUTH_FAILURES})",
    )
    parser.add_argument(
        "--lockout-seconds",
        type=float,
        default=None,
        help=f"Lockout duration in seconds (default: {int(DEFAULT_LOCKOUT_SECONDS)})",
    )
    parser.add_argument("--quiet", action="store_true", help="Suppress per-request HTTP logs")
    args = parser.parse_args(argv)

    config_path = args.config or os.environ.get("PROXY_CONFIG")
    if not config_path:
        default_cfg = os.path.join(os.path.dirname(os.path.abspath(__file__)), "config.json")
        if os.path.isfile(default_cfg):
            config_path = default_cfg

    file_cfg: Dict[str, object] = {}
    if config_path:
        with open(config_path, "r", encoding="utf-8") as fh:
            loaded = json.load(fh)
        if not isinstance(loaded, dict):
            raise ValueError("Config file root must be a JSON object")
        file_cfg = loaded

    host = (
        args.host
        or os.environ.get("PROXY_HOST")
        or (str(file_cfg["host"]) if "host" in file_cfg else DEFAULT_HOST)
    )

    env_port = os.environ.get("PROXY_PORT")
    port = (
        args.port
        if args.port is not None
        else (
            int(env_port)
            if env_port
            else int(file_cfg.get("port", DEFAULT_PORT))  # type: ignore[arg-type]
        )
    )

    token = (
        args.token
        or args.pin
        or os.environ.get("PROXY_TOKEN")
        or (str(file_cfg["token"]) if file_cfg.get("token") else "")
    )
    if not token:
        token = generate_token(32)

    if args.allow_local is not None:
        allow_local = bool(args.allow_local)
    elif os.environ.get("PROXY_ALLOW_LOCAL"):
        allow_local = _parse_bool_env("PROXY_ALLOW_LOCAL")
    else:
        allow_local = bool(file_cfg.get("allow_local", False))

    if args.prefer_delegated is not None:
        prefer_delegated = bool(args.prefer_delegated)
    elif os.environ.get("PROXY_PREFER_DELEGATED"):
        prefer_delegated = _parse_bool_env("PROXY_PREFER_DELEGATED")
    else:
        prefer_delegated = bool(file_cfg.get("prefer_delegated", False))

    allowed_hosts: Set[str] = {h.lower() for h in DEFAULT_ALLOWED_HOSTS}
    cfg_hosts = file_cfg.get("allowed_hosts")
    if isinstance(cfg_hosts, list):
        for h in cfg_hosts:
            if isinstance(h, str) and h.strip():
                allowed_hosts.add(h.strip().lower())

    env_hosts = os.environ.get("PROXY_ALLOWED_HOSTS", "")
    for item in env_hosts.split(","):
        if item.strip():
            allowed_hosts.add(item.strip().lower())

    for item in args.allow_host:
        for sub in item.split(","):
            if sub.strip():
                allowed_hosts.add(sub.strip().lower())

    raw_cfg_keys = file_cfg.get("api_keys")
    cfg_keys_dict = raw_cfg_keys if isinstance(raw_cfg_keys, dict) else None
    api_keys = collect_api_keys(cfg_keys_dict)

    ca_file = args.ca_file or os.environ.get("PROXY_CA_FILE") or (
        str(file_cfg["ca_file"]) if file_cfg.get("ca_file") else None
    )

    max_failures = (
        args.rate_limit_attempts
        if args.rate_limit_attempts is not None
        else int(file_cfg.get("max_auth_failures", DEFAULT_MAX_AUTH_FAILURES))  # type: ignore[arg-type]
    )
    lockout_seconds = (
        args.lockout_seconds
        if args.lockout_seconds is not None
        else float(file_cfg.get("lockout_seconds", DEFAULT_LOCKOUT_SECONDS))  # type: ignore[arg-type]
    )

    return ProxyConfig(
        host=host,
        port=port,
        token=token,
        allow_local=allow_local,
        prefer_delegated=prefer_delegated,
        allowed_hosts=allowed_hosts,
        api_keys=api_keys,
        ca_file=ca_file,
        max_auth_failures=max_failures,
        lockout_seconds=lockout_seconds,
        quiet=bool(args.quiet),
    )


def print_startup_banner(config: ProxyConfig, lan_ips: List[str]) -> None:
    """Print startup URL, token, delegated provider summary, and security notices."""
    line = "=" * 68
    print(line)
    print("  HauntChat - Companion Relay Proxy")
    print(line)
    if lan_ips:
        print("  Proxy URL (enter in Android app settings):")
        for ip in lan_ips:
            print(f"    -> http://{ip}:{config.port}")
    else:
        print(f"  Proxy URL: http://<PC-LAN-IP>:{config.port}")
    print(f"  Local test URL : http://127.0.0.1:{config.port}")
    print(f"  Bind address   : {config.host}:{config.port}")
    print()
    print(f"  X-Proxy-Token  : {config.token}")
    if len(config.token) < 12:
        print("  [WARN] Short PIN/token in use. Consider 16+ characters on untrusted LANs.")
    print()
    print("  Delegated Auth Providers (API keys held on PC):")
    core_providers = ("gemini", "anthropic", "openai", "openrouter", "groq")
    configured = set(config.api_keys.keys())
    for pid in core_providers:
        env_name = PROVIDER_SPECS[pid][0][0]
        status = "ENABLED  (key loaded)" if pid in configured else f"PASS-THROUGH ({env_name} not set)"
        print(f"    - {pid:<11}: {status}")
    extra = sorted(configured - set(core_providers))
    for pid in extra:
        print(f"    - {pid:<11}: ENABLED  (key loaded)")
    print()
    print(f"  Prefer Delegated : {'ON' if config.prefer_delegated else 'OFF'}")
    print(f"  Allow LAN Local  : {'ON (private IPs allowed; 169.254.169.254/localhost blocked)' if config.allow_local else 'OFF (HTTPS public AI hosts only)'}")
    print()
    print("  [SECURITY NOTICE]")
    print("  - Use this proxy ONLY inside a trusted home/private LAN.")
    print("  - Do NOT expose port", config.port, "directly to the public Internet.")
    print("  - Delegated Auth (API keys in PC env/config) prevents API keys from")
    print("    traveling over plain HTTP on your LAN.")
    print(f"  - Invalid tokens trigger a {int(config.lockout_seconds)}s lockout after {config.max_auth_failures} failures.")
    print(line)
    sys.stdout.flush()


def main(argv: Optional[Sequence[str]] = None) -> int:
    config = load_config(argv)
    server = CompanionProxyServer((config.host, config.port), config)
    lan_ips = detect_lan_ips()
    print_startup_banner(config, lan_ips)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down companion proxy...")
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
