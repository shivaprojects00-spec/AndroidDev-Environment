import os
import tempfile

import pytest
from starlette.websockets import WebSocketDisconnect

DB_FILE = tempfile.NamedTemporaryFile(suffix=".db", delete=False)
DB_FILE.close()
os.environ.setdefault("DATABASE_URL", "sqlite:///" + DB_FILE.name)
os.environ["FIXER_JWT_SECRET"] = "test-secret-that-is-long-enough-for-tests"

if os.environ["DATABASE_URL"].startswith("sqlite"):
    import json
    shard_urls = {}
    for shard_id in ("s0", "s1"):
        shard_file = tempfile.NamedTemporaryFile(suffix=f"-{shard_id}.db", delete=False)
        shard_file.close()
        shard_urls[shard_id] = "sqlite:///" + shard_file.name
    os.environ["FIXER_MESSAGE_SHARDS"] = json.dumps(shard_urls)

from datetime import datetime, timedelta, timezone
from fastapi.testclient import TestClient
from app.main import app
from app.database import Base, SessionLocal, engine
from app.models import Conversation, UserPrivacy
from app.shard_models import Message, MessageReaction, ShardBase
from app.storage import init_message_shards, select_shard_id, shard_ids, shard_session, new_message_id, choose_shard_for_new_conversation
from app.cleanup import cleanup_expired_messages

Base.metadata.drop_all(bind=engine)
Base.metadata.create_all(bind=engine)
ShardBase.metadata.drop_all(bind=engine)
init_message_shards()
client = TestClient(app)


from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
import base64

DEVICE_KEYS = {}


def public_key_text(private_key):
    raw = private_key.public_key().public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return base64.b64encode(raw).decode("ascii")


def signed_device_request(username: str, purpose: str, private_key):
    public_key = public_key_text(private_key)
    challenge_response = client.post(f"/auth/challenge/{purpose}", json={
        "username": username, "public_key": public_key,
    })
    return challenge_response, public_key


def register(username: str):
    private_key = ec.generate_private_key(ec.SECP256R1())
    challenge_response, public_key = signed_device_request(username, "register", private_key)
    assert challenge_response.status_code == 200, challenge_response.text
    challenge = challenge_response.json()
    signature = private_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    response = client.post("/auth/register-device", json={
        "challenge_id": challenge["challenge_id"],
        "signature": base64.b64encode(signature).decode("ascii"),
    })
    assert response.status_code == 201, response.text
    data = response.json()
    DEVICE_KEYS[username.casefold()] = private_key
    return data, {"Authorization": "Bearer " + data["access_token"]}


def login_device(username: str, private_key=None):
    private_key = private_key or DEVICE_KEYS[username.casefold()]
    challenge_response, _ = signed_device_request(username, "login", private_key)
    if challenge_response.status_code != 200:
        return challenge_response
    challenge = challenge_response.json()
    signature = private_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    return client.post("/auth/login-device", json={
        "challenge_id": challenge["challenge_id"],
        "signature": base64.b64encode(signature).decode("ascii"),
    })


def test_health():
    assert client.get("/health").json()["service"] == "fixer-api"


def test_device_registration_casefold_login_and_recovery():
    first, headers = register("Shiva")
    assert first["recovery_key"].startswith("FIXER-")
    duplicate = client.post("/auth/challenge/register", json={
        "username": "SHIVA", "public_key": public_key_text(ec.generate_private_key(ec.SECP256R1())),
    })
    assert duplicate.status_code == 409
    assert login_device("shiva").status_code == 200

    wrong_key = ec.generate_private_key(ec.SECP256R1())
    assert client.post("/auth/challenge/login", json={
        "username": "shiva", "public_key": public_key_text(wrong_key),
    }).status_code == 401

    replacement_key = ec.generate_private_key(ec.SECP256R1())
    recovery_challenge, _ = signed_device_request("shiva", "recover", replacement_key)
    assert recovery_challenge.status_code == 200
    challenge = recovery_challenge.json()
    signature = replacement_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    recovered = client.post(
        "/auth/recover-device",
        json={"challenge_id": challenge["challenge_id"], "signature": base64.b64encode(signature).decode("ascii"), "recovery_key": first["recovery_key"]},
    )
    assert recovered.status_code == 200
    assert recovered.json()["recovery_key"].startswith("FIXER-")
    assert login_device("shiva").status_code == 401
    assert login_device("shiva", replacement_key).status_code == 200
    assert client.get("/users/search?q=sh", headers=headers).status_code == 401


def test_pending_device_challenges_are_rate_limited():
    public_key = public_key_text(ec.generate_private_key(ec.SECP256R1()))
    for _ in range(5):
        response = client.post("/auth/challenge/register", json={
            "username": "LimitUser", "public_key": public_key,
        })
        assert response.status_code == 200
    limited = client.post("/auth/challenge/register", json={
        "username": "LimitUser", "public_key": public_key,
    })
    assert limited.status_code == 429


def test_device_challenge_signature_is_one_time_and_bound_to_key():
    private_key = ec.generate_private_key(ec.SECP256R1())
    challenge_response, _ = signed_device_request("ReplayUser", "register", private_key)
    challenge = challenge_response.json()
    other_key = ec.generate_private_key(ec.SECP256R1())
    bad_signature = other_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    bad = client.post("/auth/register-device", json={
        "challenge_id": challenge["challenge_id"], "signature": base64.b64encode(bad_signature).decode("ascii"),
    })
    assert bad.status_code == 401
    signature = private_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    proof = {"challenge_id": challenge["challenge_id"], "signature": base64.b64encode(signature).decode("ascii")}
    assert client.post("/auth/register-device", json=proof).status_code == 201
    assert client.post("/auth/register-device", json=proof).status_code == 401


def test_push_token_is_bound_to_authenticated_device():
    _, headers = register("PushUser")
    saved = client.put("/devices/push-token", json={"token": "fcm-registration-token-1234567890"}, headers=headers)
    assert saved.status_code == 200
    assert saved.json() == {"status": "push_token_saved"}
    cleared = client.delete("/devices/push-token", headers=headers)
    assert cleared.status_code == 200
    invalid = client.put("/devices/push-token", json={"token": "short"}, headers=headers)
    assert invalid.status_code == 422


def test_offline_recipient_gets_fcm_task(monkeypatch):
    import app.main as main_module
    _, sender = register("PushSender")
    _, recipient = register("PushRecipient")
    assert client.put("/devices/push-token", json={"token": "recipient-fcm-token-123456789"}, headers=recipient).status_code == 200
    conversation = client.post("/conversations", json={"username": "PushRecipient"}, headers=sender).json()["conversation_id"]
    sent_notifications = []
    monkeypatch.setattr(main_module, "send_fcm_notification", lambda *args: sent_notifications.append(args) or True)
    response = client.post(
        f"/conversations/{conversation}/messages",
        json={"client_message_id": "push-message-0001", "body": "Background hello"},
        headers=sender,
    )
    assert response.status_code == 201
    assert sent_notifications == [("recipient-fcm-token-123456789", "PushSender", "Background hello", conversation)]


def test_conversation_message_idempotency_and_membership_privacy():
    _, alice = register("Alice")
    _, bob = register("Bob")
    _, eve = register("Eve")
    created = client.post("/conversations", json={"username": "Bob"}, headers=alice)
    assert created.status_code == 201
    conversation_id = created.json()["conversation_id"]
    reused = client.post("/conversations", json={"username": "Bob"}, headers=alice)
    assert reused.status_code == 201
    assert reused.json() == {"conversation_id": conversation_id, "created": False}
    body = {"client_message_id": "device-message-0001", "body": "Hello Bob"}
    sent = client.post(f"/conversations/{conversation_id}/messages", json=body, headers=alice)
    assert sent.status_code == 201 and sent.json()["duplicate"] is False
    retry = client.post(f"/conversations/{conversation_id}/messages", json=body, headers=alice)
    assert retry.status_code == 201 and retry.json()["duplicate"] is True
    history = client.get(f"/conversations/{conversation_id}/messages", headers=bob)
    assert history.status_code == 200 and history.json()["messages"][0]["body"] == "Hello Bob"
    assert client.get(f"/conversations/{conversation_id}/messages", headers=eve).status_code == 404



def test_inbox_unread_count_reactions_and_stable_history_cursor():
    _, alice = register("InboxAlice")
    bob_data, bob = register("InboxBob")
    conversation = client.post("/conversations", json={"username": "InboxBob"}, headers=alice)
    conversation_id = conversation.json()["conversation_id"]
    first = client.post(f"/conversations/{conversation_id}/messages",
        json={"client_message_id": "inbox-message-0001", "body": "First"}, headers=alice).json()["message"]
    second = client.post(f"/conversations/{conversation_id}/messages",
        json={"client_message_id": "inbox-message-0002", "body": "Second"}, headers=alice).json()["message"]
    assert client.post(f"/messages/{first['id']}/reactions", json={"emoji": "👍"}, headers=bob).status_code == 200

    inbox = client.get("/conversations", headers=bob).json()["conversations"]
    entry = next(item for item in inbox if item["conversation_id"] == conversation_id)
    assert entry["unread_count"] == 2
    assert entry["archived"] is False

    page = client.get(f"/conversations/{conversation_id}/messages?limit=1", headers=bob).json()
    assert len(page["messages"]) == 1
    assert page["messages"][0]["id"] in {first["id"], second["id"]}
    assert page["has_more"] is True
    older = client.get(
        f"/conversations/{conversation_id}/messages?limit=1&before_id={page['messages'][0]['id']}",
        headers=bob,
    ).json()
    assert len(older["messages"]) == 1
    assert {page["messages"][0]["id"], older["messages"][0]["id"]} == {first["id"], second["id"]}
    all_messages = page["messages"] + older["messages"]
    reacted = next(item for item in all_messages if item["id"] == first["id"])
    assert reacted["reactions"] == [{"user_id": bob_data["user"]["id"], "emoji": "👍"}]

    assert client.post(f"/messages/{first['id']}/read", headers=bob).status_code == 200
    assert client.post(f"/messages/{second['id']}/read", headers=bob).status_code == 200
    refreshed = client.get("/conversations", headers=bob).json()["conversations"]
    entry = next(item for item in refreshed if item["conversation_id"] == conversation_id)
    assert entry["unread_count"] == 0

    assert client.post(f"/conversations/{conversation_id}/archive", headers=bob).status_code == 200
    archived = client.get("/conversations?archived=true", headers=bob).json()["conversations"]
    assert any(item["conversation_id"] == conversation_id and item["archived"] for item in archived)



def test_unread_count_advances_when_public_read_receipts_are_disabled():
    _, sender = register("PrivateReceiptSender")
    _, receiver = register("PrivateReceiptReader")
    conversation = client.post("/conversations", json={"username": "PrivateReceiptReader"}, headers=sender).json()["conversation_id"]
    sent = client.post(f"/conversations/{conversation}/messages",
        json={"client_message_id": "private-receipt-0001", "body": "Private read"}, headers=sender).json()["message"]
    prefs = client.put("/users/me/privacy", json={
        "profile_photo_visible": True, "about_visible": True, "read_receipts_enabled": False,
    }, headers=receiver)
    assert prefs.status_code == 200
    before = client.get("/conversations", headers=receiver).json()["conversations"]
    assert next(item for item in before if item["conversation_id"] == conversation)["unread_count"] == 1
    read = client.post(f"/messages/{sent['id']}/read", headers=receiver)
    assert read.status_code == 200 and read.json()["status"] == "read_receipts_disabled"
    after = client.get("/conversations", headers=receiver).json()["conversations"]
    assert next(item for item in after if item["conversation_id"] == conversation)["unread_count"] == 0


def test_block_report_and_blocked_messaging():
    _, carol = register("Carol")
    david, david_headers = register("David")
    user_id = david["user"]["id"]
    existing = client.post("/conversations", json={"username": "David"}, headers=carol)
    assert existing.status_code == 201
    conversation_id = existing.json()["conversation_id"]
    assert client.post(f"/users/{user_id}/block", headers=carol).status_code == 200
    blocked_list = client.get("/users/blocks", headers=carol)
    assert blocked_list.status_code == 200
    assert blocked_list.json()["blocked_users"] == [{"id": user_id, "username": "David"}]
    assert client.get("/users/blocks", headers=david_headers).json()["blocked_users"] == []
    assert client.post("/conversations", json={"username": "David"}, headers=carol).status_code == 403
    blocked_send = client.post(
        f"/conversations/{conversation_id}/messages",
        json={"client_message_id": "blocked-message-0001", "body": "Should not send"},
        headers=carol,
    )
    assert blocked_send.status_code == 403
    assert client.post(f"/users/{user_id}/report", json={"reason": "Spam messages"}, headers=carol).status_code == 201
    assert client.post(f"/users/{user_id}/report", json={"reason": "   "}, headers=carol).status_code == 422
    assert client.delete(f"/users/{user_id}/block", headers=carol).status_code == 200
    assert client.get("/users/blocks", headers=carol).json()["blocked_users"] == []


def test_auth_required_and_invalid_payloads():
    assert client.get("/conversations").status_code == 401
    assert client.post("/auth/register", json={"username": "ab"}).status_code == 410
    assert client.post("/auth/challenge/register", json={"username": "ab", "public_key": "bad"}).status_code == 422


def test_receipts_edit_delete_and_reactions():
    _, sender = register("Emma")
    recipient, receiver = register("Frank")
    conversation = client.post("/conversations", json={"username": "Frank"}, headers=sender).json()["conversation_id"]
    sent = client.post(f"/conversations/{conversation}/messages",
        json={"client_message_id": "receipt-message-0001", "body": "Original"}, headers=sender)
    assert sent.status_code == 201
    message_id = sent.json()["message"]["id"]
    assert client.post(f"/messages/{message_id}/delivered", headers=receiver).status_code == 200
    assert client.post(f"/messages/{message_id}/read", headers=receiver).status_code == 200
    assert client.post(f"/messages/{message_id}/reactions", json={"emoji": "👍"}, headers=receiver).status_code == 200
    edited = client.patch(f"/messages/{message_id}", json={"body": "Updated"}, headers=sender)
    assert edited.status_code == 200 and edited.json()["message"]["body"] == "Updated"
    assert client.delete(f"/messages/{message_id}/reactions?emoji=👍", headers=receiver).status_code == 200
    assert client.delete(f"/messages/{message_id}", headers=sender).status_code == 200
    history = client.get(f"/conversations/{conversation}/messages", headers=receiver)
    assert history.status_code == 200 and history.json()["messages"][0]["deleted"] is True



def test_websocket_delivers_messages_and_read_receipts():
    alice_data, alice = register("SocketAlice")
    bob_data, bob = register("SocketBob")
    conversation = client.post("/conversations", json={"username": "SocketBob"}, headers=alice)
    assert conversation.status_code == 201
    conversation_id = conversation.json()["conversation_id"]

    with client.websocket_connect("/ws", headers=alice) as sender_socket:
        with client.websocket_connect("/ws", headers=bob) as receiver_socket:
            assert sender_socket.receive_json()["type"] == "connected"
            assert receiver_socket.receive_json()["type"] == "connected"
            sent = client.post(
                f"/conversations/{conversation_id}/messages",
                json={"client_message_id": "socket-message-0001", "body": "Live hello"},
                headers=alice,
            )
            assert sent.status_code == 201
            event = receiver_socket.receive_json()
            assert event["type"] == "message.new"
            assert event["message"]["body"] == "Live hello"
            assert event["message"]["sender_user_id"] == alice_data["user"]["id"]
            message_id = event["message"]["id"]

            delivered = client.post(f"/messages/{message_id}/delivered", headers=bob)
            assert delivered.status_code == 200
            assert delivered.json()["changed"] is True
            delivered_event = sender_socket.receive_json()
            assert delivered_event == {"type": "message.delivered", "message_id": message_id}
            duplicate_delivery = client.post(f"/messages/{message_id}/delivered", headers=bob)
            assert duplicate_delivery.status_code == 200
            assert duplicate_delivery.json()["changed"] is False

            read = client.post(f"/messages/{message_id}/read", headers=bob)
            assert read.status_code == 200
            assert read.json()["changed"] is True
            read_event = sender_socket.receive_json()
            assert read_event == {"type": "message.read", "message_id": message_id}
            duplicate_read = client.post(f"/messages/{message_id}/read", headers=bob)
            assert duplicate_read.status_code == 200
            assert duplicate_read.json()["changed"] is False
            assert bob_data["user"]["id"] != alice_data["user"]["id"]




def test_browser_websocket_subprotocol_auth_and_typing_events():
    alice_data, alice = register("TypingAlice")
    bob_data, bob = register("TypingBob")
    conversation = client.post("/conversations", json={"username": "TypingBob"}, headers=alice).json()["conversation_id"]
    alice_token = alice["Authorization"].split(" ", 1)[1]
    bob_token = bob["Authorization"].split(" ", 1)[1]
    with client.websocket_connect(
        "/ws", subprotocols=["fixer.v1", "bearer." + alice_token],
        headers={"origin": "https://fixer-preview.onrender.com"},
    ) as sender_socket:
        with client.websocket_connect(
            "/ws", subprotocols=["fixer.v1", "bearer." + bob_token],
            headers={"origin": "https://fixer-preview.onrender.com"},
        ) as receiver_socket:
            assert sender_socket.accepted_subprotocol == "fixer.v1"
            assert receiver_socket.accepted_subprotocol == "fixer.v1"
            assert sender_socket.receive_json()["type"] == "connected"
            assert receiver_socket.receive_json()["type"] == "connected"
            sender_socket.send_json({
                "type": "typing.start", "conversation_id": conversation,
            })
            event = receiver_socket.receive_json()
            assert event["type"] == "typing"
            assert event["conversation_id"] == conversation
            assert event["user_id"] == alice_data["user"]["id"]
            assert event["username"] == "TypingAlice"
            assert event["active"] is True
            sender_socket.send_json({
                "type": "typing.stop", "conversation_id": conversation,
            })
            stopped = receiver_socket.receive_json()
            assert stopped["type"] == "typing" and stopped["active"] is False
            assert bob_data["user"]["id"] != alice_data["user"]["id"]


def test_device_recovery_expires_existing_websocket_sessions():
    account, headers = register("SocketRecovery")
    replacement_key = ec.generate_private_key(ec.SECP256R1())
    challenge_response, _ = signed_device_request("SocketRecovery", "recover", replacement_key)
    challenge = challenge_response.json()
    signature = replacement_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    with client.websocket_connect("/ws", headers=headers) as socket:
        assert socket.receive_json()["type"] == "connected"
        recovered = client.post("/auth/recover-device", json={
            "challenge_id": challenge["challenge_id"],
            "signature": base64.b64encode(signature).decode("ascii"),
            "recovery_key": account["recovery_key"],
        })
        assert recovered.status_code == 200
        assert socket.receive_json() == {"type": "session.expired"}
    assert client.get("/conversations", headers=headers).status_code == 401


def test_websocket_rejects_missing_authentication():
    with pytest.raises(WebSocketDisconnect) as disconnected:
        with client.websocket_connect("/ws") as socket:
            socket.receive_json()
    assert disconnected.value.code == 4401



def test_message_shard_routing_is_stable_and_distributed():
    configured = shard_ids()
    assert configured
    assert select_shard_id("conversation-stable-001") == select_shard_id("conversation-stable-001")
    assert select_shard_id("conversation-stable-001", configured) in configured
    if len(configured) > 1:
        selected = {select_shard_id(f"conversation-{index}", configured) for index in range(200)}
        assert selected == set(configured)


def test_messages_are_stored_with_twenty_day_expiry_and_cleanup_removes_expired_rows():
    sender_data, sender = register("RetentionSender")
    recipient, _ = register("RetentionRecipient")
    created = client.post("/conversations", json={"username": "RetentionRecipient"}, headers=sender)
    assert created.status_code == 201
    conversation_id = created.json()["conversation_id"]
    conversation = next(item for item in client.get("/conversations", headers=sender).json()["conversations"] if item["conversation_id"] == conversation_id)
    assert conversation["storage_available"] is True
    with SessionLocal() as primary_db:
        stored_conversation = primary_db.get(Conversation, conversation_id)
        shard_id = stored_conversation.storage_shard
    now = datetime.now(timezone.utc)
    message_id = new_message_id(shard_id)
    with shard_session(shard_id) as shard_db:
        shard_db.add(Message(
            id=message_id,
            conversation_id=conversation_id,
            sender_user_id=recipient["user"]["id"],
            client_message_id="expired-retention-message-01",
            body="This should expire",
            created_at=now - timedelta(days=21),
            expires_at=now - timedelta(seconds=1),
        ))
        shard_db.flush()
        shard_db.add(MessageReaction(message_id=message_id, user_id=sender_data["user"]["id"], emoji="👍"))
        shard_db.commit()
    result = cleanup_expired_messages(now=now)
    assert result["messages_deleted"] == 1
    assert result["reactions_deleted"] == 1
    with shard_session(shard_id) as shard_db:
        assert shard_db.get(Message, message_id) is None




def test_retention_cleanup_preserves_conversation_when_owning_shard_is_unavailable(monkeypatch):
    _, owner = register("RetentionShardOwner")
    register("RetentionShardPeer")
    created = client.post(
        "/conversations", json={"username": "RetentionShardPeer"}, headers=owner
    )
    assert created.status_code == 201, created.text
    conversation_id = created.json()["conversation_id"]

    with SessionLocal() as db:
        conversation = db.get(Conversation, conversation_id)
        conversation.created_at = datetime.now(timezone.utc) - timedelta(days=30)
        shard_id = conversation.storage_shard
        db.commit()

    import app.cleanup as cleanup_module

    def unavailable_shard(_shard_id):
        raise RuntimeError("simulated shard outage")

    monkeypatch.setattr(cleanup_module, "shard_session", unavailable_shard)
    result = cleanup_module.cleanup_expired_messages()

    assert shard_id in result["shards_failed"]
    with SessionLocal() as db:
        assert db.get(Conversation, conversation_id) is not None


def test_each_message_has_one_shard_copy_and_twenty_day_expiry(monkeypatch):
    _, sender = register("SingleCopySender")
    _, recipient = register("SingleCopyRecipient")
    conversation_id = client.post(
        "/conversations", json={"username": "SingleCopyRecipient"}, headers=sender
    ).json()["conversation_id"]
    response = client.post(
        f"/conversations/{conversation_id}/messages",
        json={"client_message_id": "single-copy-message-0001", "body": "Only one stored copy"},
        headers=sender,
    )
    assert response.status_code == 201
    message_id = response.json()["message"]["id"]
    shard_id = message_id.split("_", 1)[0]
    assert shard_id in shard_ids()
    now = datetime.now(timezone.utc)
    with shard_session(shard_id) as owner_db:
        stored = owner_db.get(Message, message_id)
        assert stored is not None
        remaining = stored.expires_at
        if remaining.tzinfo is None:
            remaining = remaining.replace(tzinfo=timezone.utc)
        assert timedelta(days=19) < remaining - now < timedelta(days=21)
    for other_shard in shard_ids():
        if other_shard == shard_id:
            continue
        with shard_session(other_shard) as other_db:
            assert other_db.get(Message, message_id) is None


def test_new_conversation_allocator_skips_full_or_unavailable_shards(monkeypatch):
    configured = shard_ids()
    if len(configured) < 2:
        pytest.skip("Two configured shards are needed to verify allocator fallback")
    import app.storage as storage_module
    probe_id = "fallback-allocation-probe"
    ranked = sorted(
        configured,
        key=lambda shard_id: __import__("hashlib").sha256(
            f"{probe_id}:{shard_id}".encode("utf-8")
        ).digest(),
        reverse=True,
    )
    def fake_stat(shard_id):
        if shard_id == ranked[0]:
            return {"available": True, "storage_bytes": 900, "limit_bytes": 1000,
                    "accepting_new_conversations": False}
        return {"available": True, "storage_bytes": 100, "limit_bytes": 1000,
                "accepting_new_conversations": True}
    monkeypatch.setattr(storage_module, "get_shard_storage_stat", fake_stat)
    assert choose_shard_for_new_conversation(probe_id) == ranked[1]


def create_password_account(username, phone, email, password="strong-password-123"):
    private_key = ec.generate_private_key(ec.SECP256R1())
    challenge_response, _ = signed_device_request(username, "register", private_key)
    assert challenge_response.status_code == 200, challenge_response.text
    challenge = challenge_response.json()
    signature = private_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    response = client.post("/auth/register-account", json={
        "challenge_id": challenge["challenge_id"],
        "signature": base64.b64encode(signature).decode("ascii"),
        "phone_number": phone,
        "email": email,
        "password": password,
    })
    return response, private_key


def password_login(identifier, password, private_key=None):
    private_key = private_key or ec.generate_private_key(ec.SECP256R1())
    public_key = public_key_text(private_key)
    challenge_response = client.post("/auth/password-challenge", json={
        "identifier": identifier, "public_key": public_key,
    })
    assert challenge_response.status_code == 200, challenge_response.text
    challenge = challenge_response.json()
    signature = private_key.sign(challenge["challenge"].encode(), ec.ECDSA(hashes.SHA256()))
    return client.post("/auth/password-login", json={
        "challenge_id": challenge["challenge_id"],
        "signature": base64.b64encode(signature).decode("ascii"),
        "password": password,
    })


def test_phone_email_username_password_auth_and_forgot_password():
    created, original_device = create_password_account(
        "AccountUser", "+919876543210", "account-user@example.test")
    assert created.status_code == 201, created.text
    data = created.json()
    assert data["recovery_key"].startswith("FIXER-")
    assert password_login("+919876543210", "strong-password-123", original_device).status_code == 200
    assert password_login("account-user@example.test", "strong-password-123").status_code == 200
    assert password_login("accountuser", "wrong-password").status_code == 401

    reset = client.post("/auth/forgot-password", json={
        "identifier": "AccountUser",
        "recovery_key": data["recovery_key"],
        "new_password": "new-password-456",
    })
    assert reset.status_code == 200, reset.text
    rotated_key = reset.json()["recovery_key"]
    assert rotated_key.startswith("FIXER-")
    assert password_login("account-user@example.test", "new-password-456").status_code == 200
    rejected_old_key = client.post("/auth/forgot-password", json={
        "identifier": "+919876543210",
        "recovery_key": data["recovery_key"],
        "new_password": "another-password-789",
    })
    assert rejected_old_key.status_code == 401


def test_existing_device_account_upgrade_persists_phone_email_and_password():
    _, headers = register("LegacyUpgrade")
    upgraded = client.put("/auth/account", headers=headers, json={
        "phone_number": "+919812345678",
        "email": "legacy-upgrade@example.test",
        "password": "upgrade-password-123",
    })
    assert upgraded.status_code == 200, upgraded.text
    assert upgraded.json()["user"]["phone_number"] == "+919812345678"
    assert password_login("legacy-upgrade@example.test", "upgrade-password-123").status_code == 200


def test_username_search_matches_partial_case_insensitive_and_hides_self():
    _, owner_headers = register("SearchOwner")
    register("FindMeAlpha")
    register("AnotherFindMe")
    response = client.get("/users/search?q=indme", headers=owner_headers)
    assert response.status_code == 200, response.text
    usernames = {row["username"] for row in response.json()["users"]}
    assert usernames == {"FindMeAlpha", "AnotherFindMe"}
    own = client.get("/users/search?q=SearchOwner", headers=owner_headers)
    assert own.status_code == 200
    assert own.json()["users"] == []



def test_same_indian_mobile_number_supports_three_accounts_only():
    phone = "+919000000001"
    first, _ = create_password_account("PhoneOwnerOne", phone, "phone-one@example.test")
    second, _ = create_password_account("PhoneOwnerTwo", phone, "phone-two@example.test")
    third, _ = create_password_account("PhoneOwnerThree", phone, "phone-three@example.test")
    assert first.status_code == 201, first.text
    assert second.status_code == 201, second.text
    assert third.status_code == 201, third.text
    fourth, _ = create_password_account("PhoneOwnerFour", phone, "phone-four@example.test")
    assert fourth.status_code == 409
    assert "three-account limit" in fourth.json()["detail"]


def test_account_password_requires_letters_numbers_and_symbol():
    response, _ = create_password_account(
        "WeakPasswordUser", "+919876543211", "weak-password@example.test",
        password="lettersandnumbers123"
    )
    assert response.status_code == 422



def test_profile_photo_persists_and_can_be_removed():
    import base64
    _, headers = register("ProfilePhotoUser")
    photo = base64.b64encode(b"small-test-jpeg-bytes").decode("ascii")
    updated = client.put("/users/me/profile", json={
        "display_name": "Profile Photo",
        "bio": "Photo persistence test",
        "photo_data": photo,
        "photo_mime": "image/jpeg",
    }, headers=headers)
    assert updated.status_code == 200, updated.text
    assert updated.json()["profile"]["photo_data"] == photo
    fetched = client.get("/users/me/profile", headers=headers)
    assert fetched.status_code == 200
    assert fetched.json()["profile"]["photo_data"] == photo
    removed = client.delete("/users/me/profile/photo", headers=headers)
    assert removed.status_code == 200
    assert client.get("/users/me/profile", headers=headers).json()["profile"]["photo_data"] is None


def test_password_change_requires_current_password_and_updates_hash():
    from app.models import User
    from app.security import hash_secret, verify_secret
    from sqlalchemy import select
    _, headers = register("PasswordChangeUser")
    with SessionLocal() as db:
        user = db.scalar(select(User).where(User.username_normalized == "passwordchangeuser"))
        user.password_hash = hash_secret("OldPass123!")
        db.commit()
    wrong = client.post("/auth/change-password", json={
        "current_password": "WrongPass123!", "new_password": "NewPass456!",
    }, headers=headers)
    assert wrong.status_code == 401
    changed = client.post("/auth/change-password", json={
        "current_password": "OldPass123!", "new_password": "NewPass456!",
    }, headers=headers)
    assert changed.status_code == 200
    with SessionLocal() as db:
        user = db.scalar(select(User).where(User.username_normalized == "passwordchangeuser"))
        assert verify_secret("NewPass456!", user.password_hash)



def test_privacy_preferences_hide_profile_fields_and_disable_read_receipts():
    import base64
    _, alice = register("PrivacyAlice")
    bob, bob_headers = register("PrivacyBob")
    photo = base64.b64encode(b"privacy-test-photo").decode("ascii")
    assert client.put("/users/me/profile", json={
        "display_name": "Bob", "bio": "Private about", "photo_data": photo,
        "photo_mime": "image/jpeg",
    }, headers=bob_headers).status_code == 200
    saved = client.put("/users/me/privacy", json={
        "profile_photo_visible": False, "about_visible": False, "read_receipts_enabled": False,
    }, headers=bob_headers)
    assert saved.status_code == 200
    assert saved.json()["privacy"]["read_receipts_enabled"] is False
    public = client.get("/users/PrivacyBob/profile", headers=alice)
    assert public.status_code == 200
    assert public.json()["profile"]["photo_data"] is None
    assert public.json()["profile"]["bio"] == ""
    search = client.get("/users/search?q=PrivacyBob", headers=alice)
    peer = next(item for item in search.json()["users"] if item["username"] == "PrivacyBob")
    assert peer["photo_data"] is None and peer["bio"] == ""

    conversation = client.post("/conversations", json={"username": "PrivacyBob"}, headers=alice).json()["conversation_id"]
    sent = client.post(f"/conversations/{conversation}/messages", json={
        "client_message_id": "privacy-read-message-01", "body": "No read receipt",
    }, headers=alice)
    message_id = sent.json()["message"]["id"]
    read = client.post(f"/messages/{message_id}/read", headers=bob_headers)
    assert read.status_code == 200
    assert read.json()["status"] == "read_receipts_disabled"
    history = client.get(f"/conversations/{conversation}/messages", headers=alice)
    assert history.json()["messages"][0]["read_at"] is None
    assert history.json()["messages"][0]["delivered_at"] is not None



def test_conversation_archive_is_private_and_can_be_restored():
    _, alice = register("ArchiveAlice")
    _, bob = register("ArchiveBob")
    created = client.post("/conversations", json={"username": "ArchiveBob"}, headers=alice)
    assert created.status_code == 201
    conversation_id = created.json()["conversation_id"]

    assert any(item["conversation_id"] == conversation_id for item in client.get("/conversations", headers=alice).json()["conversations"])
    archived = client.post(f"/conversations/{conversation_id}/archive", headers=alice)
    assert archived.status_code == 200
    assert all(item["conversation_id"] != conversation_id for item in client.get("/conversations", headers=alice).json()["conversations"])
    assert any(item["conversation_id"] == conversation_id for item in client.get("/conversations?archived=true", headers=alice).json()["conversations"])
    assert any(item["conversation_id"] == conversation_id for item in client.get("/conversations", headers=bob).json()["conversations"])

    restored = client.delete(f"/conversations/{conversation_id}/archive", headers=alice)
    assert restored.status_code == 200
    assert any(item["conversation_id"] == conversation_id for item in client.get("/conversations", headers=alice).json()["conversations"])
    assert client.get("/conversations?archived=true", headers=alice).json()["conversations"] == []
