import asyncio
import sys
from pathlib import Path

import httpx
import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import app as service


@pytest.fixture
def configured_providers(monkeypatch):
    providers = {
        "groq": {
            "name": "Test Provider",
            "endpoint": "https://upstream.test/v1",
            "api_key": "upstream-key",
            "model": "test-model",
            "vision_model": "test-vision-model",
        }
    }
    monkeypatch.setattr(service, "PROVIDERS", providers)
    return providers


@pytest.fixture
def client(monkeypatch, configured_providers):
    monkeypatch.setattr(service, "AUTH_SECRET", "test-secret")
    monkeypatch.setattr(service, "ADMIN_USERNAME", "admin")
    monkeypatch.setattr(service, "ADMIN_PASSWORD", "admin-pass")
    monkeypatch.setattr(service, "USER_ACCESS_KEY", "user-key")
    monkeypatch.setattr(service, "ACTIVE_SYSTEM_PROMPT", service.SYSTEM_PROMPT)
    monkeypatch.setattr(service, "ACTIVE_TEMPERATURE", 0.3)
    monkeypatch.setattr(service, "ACTIVE_DEFAULT_MAX_TOKENS", 450)
    monkeypatch.setattr(service, "ACTIVE_SESSION_MESSAGE_CAP", 50)
    monkeypatch.setattr(service, "ACTIVE_SESSION_TOKEN_CAP", 20_000)
    service.SESSION_USAGE.clear()
    service.SYNCED_SESSIONS.clear()
    service.USAGE_STATS.update(
        request_count=0,
        requests_by_role={"admin": 0, "user": 0},
        tokens_total=0,
        token_samples=0,
        latency_total_ms=0.0,
        latency_samples=0,
    )
    with TestClient(service.app) as test_client:
        yield test_client


def auth_headers(role="user", username="tester"):
    return {"Authorization": f"Bearer {service.create_token(role, username)}"}


class FakeResponse:
    def __init__(self, status_code=200, body=None, text="", lines=()):
        self.status_code = status_code
        self.body = body or {}
        self.text = text
        self.lines = lines

    def json(self):
        return self.body

    async def aread(self):
        return self.text.encode()

    async def aiter_lines(self):
        for line in self.lines:
            yield line

    def raise_for_status(self):
        if self.status_code >= 400:
            raise httpx.HTTPStatusError(
                "upstream failed",
                request=httpx.Request("POST", "https://upstream.test"),
                response=httpx.Response(self.status_code),
            )


class FakeStream:
    def __init__(self, response):
        self.response = response

    async def __aenter__(self):
        return self.response

    async def __aexit__(self, *_):
        return None


class FakeAsyncClient:
    def __init__(self, responses):
        self.responses = iter(responses)
        self.last_request = None

    async def __aenter__(self):
        return self

    async def __aexit__(self, *_):
        return None

    async def post(self, *_args, **_kwargs):
        self.last_request = (_args, _kwargs)
        return next(self.responses)

    def stream(self, *_args, **_kwargs):
        self.last_request = (_args, _kwargs)
        return FakeStream(next(self.responses))


def test_health_index_and_auth_routes(client):
    assert service.app.title == "Arthur AI"
    assert service.SYSTEM_PROMPT.startswith("You are Arthur AI")
    assert client.get("/health").json() == {"status": "ok"}
    assert client.get("/").status_code == 200

    admin = client.post(
        "/api/auth/login",
        json={"username": "admin", "password": "admin-pass"},
    )
    assert admin.status_code == 200
    assert admin.json()["role"] == "admin"
    user = client.post(
        "/api/auth/login",
        json={"username": "", "password": "user-key"},
    )
    assert user.json()["role"] == "user"
    assert client.post("/api/auth/login", json={"password": "bad"}).status_code == 401
    assert client.get(
        "/api/auth/me", headers=auth_headers(username="alice")
    ).json() == {"role": "user", "username": "alice"}
    assert client.get("/api/auth/me").status_code == 401


def test_token_validation_and_auth_configuration(monkeypatch):
    monkeypatch.setattr(service, "AUTH_SECRET", "")
    with pytest.raises(service.HTTPException) as error:
        service.create_token("user", "name")
    assert error.value.status_code == 503

    monkeypatch.setattr(service, "AUTH_SECRET", "test-secret")
    request = httpx.Request("GET", "https://service.test", headers={
        "Authorization": "Bearer invalid.token"
    })
    scope = {
        "type": "http",
        "method": "GET",
        "path": "/",
        "headers": [(b"authorization", b"Bearer invalid.token")],
        "query_string": b"",
        "server": ("test", 80),
        "client": ("test", 1),
        "scheme": "http",
    }
    with pytest.raises(service.HTTPException) as error:
        service.get_token_claims(service.Request(scope))
    assert error.value.status_code == 401
    assert request.method == "GET"


def test_authenticated_session_sync_is_account_scoped(client):
    user = auth_headers(username="alice")
    payload = {
        "active_session_id": "chat-1",
        "sessions": [{
            "id": "chat-1",
            "title": " A title longer than sixty characters " * 2,
            "summary": "summary",
            "messages": [
                {"role": "user", "content": "question"},
                {"role": "system", "content": "filtered"},
            ],
        }],
    }
    response = client.put("/api/sessions", headers=user, json=payload)
    saved = response.json()
    assert saved["active_session_id"] == "chat-1"
    assert len(saved["sessions"][0]["title"]) <= 60
    assert [message["role"] for message in saved["sessions"][0]["messages"]] == ["user"]
    assert client.get("/api/sessions", headers=user).json() == saved
    assert client.get("/api/sessions", headers=auth_headers(username="bob")).json()["sessions"] == []
    assert client.get("/api/sessions").status_code == 401


def test_admin_settings_usage_and_access(client):
    admin = auth_headers("admin", "admin")
    user = auth_headers()
    assert client.get("/api/admin/settings", headers=user).status_code == 403
    assert client.get("/api/admin/settings", headers=admin).status_code == 200
    settings = {
        "system_prompt": "New prompt",
        "temperature": 0.7,
        "default_max_tokens": 700,
        "session_message_cap": 80,
        "session_token_cap": 30000,
    }
    changed = client.put("/api/admin/settings", headers=admin, json=settings)
    assert changed.status_code == 200
    assert changed.json()["system_prompt"] == "New prompt"
    assert client.put(
        "/api/admin/settings", headers=admin, json={**settings, "system_prompt": " "}
    ).status_code == 422
    assert client.get("/api/admin/health", headers=admin).json()["status"] == "ok"
    assert client.get("/api/admin/usage", headers=admin).json()["request_count"] == 0
    assert client.get("/api/admin/usage", headers=user).status_code == 403


def test_message_content_and_payload_validation(configured_providers):
    image = "data:image/webp;base64,AAAA"
    content = [
        {"type": "text", "text": "Describe"},
        {"type": "image_url", "image_url": {"url": image}},
    ]
    assert service.normalize_message_content(" hello ") == " hello "
    assert service.message_text(content) == "Describe\n[1 image attached]"
    assert service.trim_message_content("abcdef", 3) == "abc"
    assert service.trim_message_content(content, 3) == [
        {"type": "text", "text": "Des"},
        {"type": "image_url", "image_url": {"url": image}},
    ]
    request = service.ChatRequest(messages=[
        service.ChatMessage(role="user", content=content),
        service.ChatMessage(role="assistant", content="Earlier " * 200),
        service.ChatMessage(role="user", content="Latest"),
    ])
    payload, saved, has_image = service.build_windowed_payload(
        request, stream=True, provider="auto"
    )
    assert payload["model"] == "test-vision-model"
    assert has_image
    assert payload["stream_options"] == {"include_usage": True}
    assert payload["messages"][-1]["content"] == "Latest"
    assert saved == 0
    plain, _, _ = service.build_windowed_payload(
        service.ChatRequest(messages=[service.ChatMessage(role="user", content="Hi")]),
        stream=False,
        provider="auto",
    )
    assert plain["model"] == "test-model"
    assert "stream_options" not in plain
    with pytest.raises(service.HTTPException):
        service.normalize_message_content([{"type": "image_url", "image_url": {"url": "https://bad.test"}}])
    with pytest.raises(service.HTTPException):
        service.normalize_message_content([{"type": "unknown"}])


def test_chat_url_headers_and_usage_helpers(configured_providers):
    assert service.normalize_chat_completions_url(None).endswith("/v1/chat/completions")
    assert service.normalize_chat_completions_url("https://x.test/v1").endswith("/chat/completions")
    assert service.normalize_chat_completions_url("https://x.test/v1/chat/completions").endswith("/chat/completions")
    assert service.build_upstream_headers("groq")["Authorization"] == "Bearer upstream-key"
    assert service.combine_usage([None, {"prompt_tokens": 3, "completion_tokens": 2}]) == {
        "prompt_tokens": 3, "completion_tokens": 2
    }
    assert service.combine_usage([{"prompt_tokens": "3"}]) is None
    service.record_request("user")
    service.record_request_result([{"prompt_tokens": 3, "completion_tokens": 2}], 12)
    assert service.USAGE_STATS["request_count"] == 1
    assert service.USAGE_STATS["tokens_total"] == 5
    assert service.USAGE_STATS["latency_samples"] == 1


def test_session_usage_reservations_and_limits(configured_providers):
    request = service.ChatRequest(
        session_id="quota",
        messages=[service.ChatMessage(role="user", content="question")],
    )
    payload, _, _ = service.build_windowed_payload(
        request, False, provider="auto"
    )
    reservation = service.reserve_session_usage(request, "user", payload)
    assert reservation[0] == "user:quota"
    service.settle_session_usage(reservation, [{"prompt_tokens": 10, "completion_tokens": 5}])
    assert service.SESSION_USAGE["user:quota"]["tokens"] == 15
    assert service.reserve_session_usage(request, "admin", payload) is None

    service.SESSION_USAGE["user:quota"]["messages"] = service.ACTIVE_SESSION_MESSAGE_CAP
    with pytest.raises(service.HTTPException) as error:
        service.reserve_session_usage(request, "user", payload)
    assert error.value.status_code == 429
    service.SESSION_USAGE["user:quota"] = {
        "messages": 0, "tokens": service.ACTIVE_SESSION_TOKEN_CAP, "reserved_tokens": 0
    }
    with pytest.raises(service.HTTPException):
        service.reserve_session_usage(request, "user", payload)
    service.settle_session_usage(None, [])


def test_summary_update_success_and_failure():
    response = FakeResponse(body={
        "usage": {"prompt_tokens": 2, "completion_tokens": 1},
        "choices": [{"message": {"content": "updated"}}],
    })
    client = FakeAsyncClient([response])
    result = asyncio.run(service.update_rolling_summary(
        client, "https://upstream.test", {}, "model", "prior",
        [{"role": "user", "content": "new context"}],
    ))
    assert result == ("updated", {"prompt_tokens": 2, "completion_tokens": 1})
    client = FakeAsyncClient([FakeResponse(status_code=503)])
    result = asyncio.run(service.update_rolling_summary(
        client, "https://upstream.test", {}, "model", "prior",
        [{"role": "user", "content": "new context"}],
    ))
    assert result == ("prior", None)
    assert asyncio.run(service.update_rolling_summary(
        client, "url", {}, "model", "prior", []
    )) == ("prior", None)


def test_chat_sync_success_and_upstream_failure(client, monkeypatch):
    response = FakeResponse(body={
        "usage": {"prompt_tokens": 5, "completion_tokens": 2},
        "choices": [{"message": {"content": "answer"}}],
    })
    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **_: FakeAsyncClient([response]))
    request = {"session_id": "sync", "messages": [{"role": "user", "content": "hello"}]}
    result = client.post("/api/chat/sync", headers=auth_headers(), json=request)
    assert result.status_code == 200
    assert result.json()["reply"] == "answer"
    assert service.SESSION_USAGE["user:sync"]["tokens"] == 7

    response = FakeResponse(status_code=503, text="unavailable")
    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **_: FakeAsyncClient([response]))
    failed = client.post("/api/chat/sync", headers=auth_headers(), json=request)
    assert failed.status_code == 502
    assert failed.json()["detail"] == (
        "All configured providers failed: groq "
        "(https://upstream.test/v1/chat/completions) returned HTTP 503: unavailable"
    )


def test_chat_stream_emits_tokens_and_upstream_errors(client, monkeypatch):
    lines = [
        'data: {"choices":[{"delta":{"content":"hello"}}]}',
        "data: not-json",
        "data: [DONE]",
    ]
    response = FakeResponse(lines=lines)
    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **_: FakeAsyncClient([response]))
    request = {"session_id": "stream", "messages": [{"role": "user", "content": "hello"}]}
    result = client.post("/api/chat", headers=auth_headers(), json=request)
    assert result.status_code == 200
    assert '"token": "hello"' in result.text
    assert '"done": true' in result.text

    response = FakeResponse(status_code=503, text="unavailable")
    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **_: FakeAsyncClient([response]))
    failed = client.post("/api/chat", headers=auth_headers(), json=request)
    assert (
        '"error": "POST /api/chat: All configured providers failed: groq '
        '(https://upstream.test/v1/chat/completions) returned HTTP 503: unavailable"'
    ) in failed.text


def test_android_chat_contract_uses_backend_route_and_multimodal_message(client, monkeypatch):
    image = "data:image/png;base64,AAAA"
    request = {
        "provider": "auto",
        "messages": [
            {"role": "user", "content": [
                {"type": "text", "text": "Describe this"},
                {"type": "image_url", "image_url": {"url": image}},
            ]},
        ],
    }
    upstream = FakeAsyncClient([FakeResponse(lines=["data: [DONE]"])])
    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **_: upstream)

    response = client.post("/api/chat", headers=auth_headers(), json=request)

    assert response.status_code == 200
    assert upstream.last_request[0][0] == "POST"
    sent = upstream.last_request[1]["json"]
    assert sent["messages"][-1]["content"][-1]["image_url"]["url"] == image
    assert client.post("/api/chat/stream", headers=auth_headers(), json=request).status_code == 404


def test_chat_limit_and_sse_failure_paths(client, monkeypatch):
    service.SESSION_USAGE["user:limited"] = {
        "messages": service.ACTIVE_SESSION_MESSAGE_CAP,
        "tokens": 0,
        "reserved_tokens": 0,
    }
    request = {"session_id": "limited", "messages": [{"role": "user", "content": "hello"}]}
    limited = client.post("/api/chat", headers=auth_headers(), json=request)
    assert limited.status_code == 429

    class BrokenAsyncClient(FakeAsyncClient):
        async def __aenter__(self):
            raise RuntimeError("network unavailable")

    monkeypatch.setattr(service.httpx, "AsyncClient", lambda **_: BrokenAsyncClient([]))
    request["session_id"] = "broken"
    failed = client.post("/api/chat", headers=auth_headers(), json=request)
    assert '"error": "POST /api/chat: network unavailable"' in failed.text
