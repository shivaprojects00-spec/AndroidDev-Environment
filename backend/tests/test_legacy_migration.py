from contextlib import contextmanager
from datetime import datetime, timedelta, timezone

from sqlalchemy import create_engine, text, select
from sqlalchemy.orm import Session

from app.database import Base
from app.models import Conversation
from app.shard_models import Message, MessageReaction, ShardBase
import app.legacy_migration as migration


def _primary_with_legacy_rows(created_at):
    primary = create_engine("sqlite:///:memory:")
    Base.metadata.create_all(primary)
    with primary.begin() as connection:
        connection.execute(text(
            "INSERT INTO conversations (id, is_group, storage_shard, created_at) "
            "VALUES ('conversation-legacy-01', 0, 's0', :created)"
        ), {"created": datetime.now(timezone.utc)})
        connection.execute(text("""
            CREATE TABLE messages (
                id VARCHAR(36) PRIMARY KEY,
                conversation_id VARCHAR(36) NOT NULL,
                sender_user_id VARCHAR(36) NOT NULL,
                client_message_id VARCHAR(64) NOT NULL,
                body TEXT NOT NULL,
                created_at DATETIME NOT NULL,
                edited_at DATETIME,
                deleted_at DATETIME,
                delivered_at DATETIME,
                read_at DATETIME
            )
        """))
        connection.execute(text("""
            CREATE TABLE message_reactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                message_id VARCHAR(36) NOT NULL,
                user_id VARCHAR(36) NOT NULL,
                emoji VARCHAR(16) NOT NULL,
                created_at DATETIME NOT NULL
            )
        """))
        connection.execute(text("""
            INSERT INTO messages
                (id, conversation_id, sender_user_id, client_message_id, body, created_at)
            VALUES
                ('legacy-message-001', 'conversation-legacy-01', 'legacy-sender-01',
                 'legacy-client-message-001', 'Keep this old chat', :created)
        """), {"created": created_at})
        connection.execute(text("""
            INSERT INTO message_reactions (message_id, user_id, emoji, created_at)
            VALUES ('legacy-message-001', 'legacy-reactor-01', '👍', :created)
        """), {"created": created_at})
    return primary


def _install_test_shard(monkeypatch):
    shard_engine = create_engine("sqlite:///:memory:")
    ShardBase.metadata.create_all(shard_engine)

    @contextmanager
    def open_shard(shard_id):
        assert shard_id == "s0"
        with Session(shard_engine) as session:
            yield session

    monkeypatch.setattr(migration, "shard_ids", lambda: ("s0",))
    monkeypatch.setattr(migration, "shard_session", open_shard)
    monkeypatch.setattr(migration, "shard_uses_primary", lambda _shard_id: False)
    return shard_engine


def test_legacy_messages_and_reactions_move_once_after_verification(monkeypatch):
    created = datetime.now(timezone.utc) - timedelta(days=2)
    primary = _primary_with_legacy_rows(created)
    shard = _install_test_shard(monkeypatch)
    monkeypatch.setattr(migration, "primary_engine", primary)

    result = migration.migrate_legacy_messages()
    assert result["status"] == "completed"
    assert result["messages_migrated"] == 1
    assert result["reactions_migrated"] == 1

    with Session(shard) as session:
        message = session.get(Message, "s0_legacy-message-001")
        assert message is not None
        assert message.body == "Keep this old chat"
        assert message.expires_at.replace(tzinfo=timezone.utc) > datetime.now(timezone.utc)
        reaction = session.scalar(select(MessageReaction).where(
            MessageReaction.message_id == "s0_legacy-message-001"
        ))
        assert reaction is not None and reaction.emoji == "👍"

    with primary.connect() as connection:
        assert connection.execute(text("SELECT COUNT(*) FROM messages")).scalar_one() == 0
        assert connection.execute(text("SELECT COUNT(*) FROM message_reactions")).scalar_one() == 0

    assert migration.migrate_legacy_messages()["status"] == "already_completed"


def test_expired_legacy_messages_are_not_migrated(monkeypatch):
    created = datetime.now(timezone.utc) - timedelta(days=21)
    primary = _primary_with_legacy_rows(created)
    shard = _install_test_shard(monkeypatch)
    monkeypatch.setattr(migration, "primary_engine", primary)

    result = migration.migrate_legacy_messages()
    assert result["messages_migrated"] == 0
    assert result["expired_messages_removed"] == 1
    with Session(shard) as session:
        assert session.get(Message, "s0_legacy-message-001") is None
    with primary.connect() as connection:
        assert connection.execute(text("SELECT COUNT(*) FROM messages")).scalar_one() == 0


def test_legacy_rows_are_retained_when_target_shard_is_unavailable(monkeypatch):
    created = datetime.now(timezone.utc) - timedelta(days=1)
    primary = _primary_with_legacy_rows(created)
    monkeypatch.setattr(migration, "primary_engine", primary)
    monkeypatch.setattr(migration, "shard_ids", lambda: ("s0",))
    monkeypatch.setattr(migration, "shard_uses_primary", lambda _shard_id: False)

    @contextmanager
    def unavailable(_shard_id):
        raise RuntimeError("shard unavailable")
        yield

    monkeypatch.setattr(migration, "shard_session", unavailable)
    try:
        migration.migrate_legacy_messages()
        assert False, "migration should stop if target shard is unavailable"
    except RuntimeError as exc:
        assert "shard unavailable" in str(exc)

    with primary.connect() as connection:
        assert connection.execute(text("SELECT COUNT(*) FROM messages")).scalar_one() == 1
        assert connection.execute(text("SELECT COUNT(*) FROM message_reactions")).scalar_one() == 1
