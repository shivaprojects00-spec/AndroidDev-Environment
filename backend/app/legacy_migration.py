"""One-time, verify-before-delete migration of pre-sharding chat rows.

Old releases stored messages and reactions in the metadata database. Current
releases store them in one assigned message shard. This migration preserves
unexpired legacy messages and only clears source rows after target verification.
"""
from datetime import datetime, timedelta, timezone

from sqlalchemy import inspect, select, text, func

from app.database import engine as primary_engine
from app.shard_models import Message, MessageReaction
from app.storage import shard_ids, shard_session, shard_uses_primary

MIGRATION_KEY = "legacy_messages_to_shards_v1"


def _as_utc(value) -> datetime:
    if isinstance(value, str):
        value = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if not isinstance(value, datetime):
        raise RuntimeError("Legacy message has an invalid created_at value")
    return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)


def migrate_legacy_messages() -> dict:
    """Move legacy primary-DB message rows once, retaining source until verified."""
    inspector = inspect(primary_engine)
    tables = set(inspector.get_table_names())
    if "messages" not in tables:
        return {"status": "not_needed", "messages_migrated": 0, "reactions_migrated": 0}

    message_columns = {column["name"] for column in inspector.get_columns("messages")}
    required = {"id", "conversation_id", "sender_user_id", "client_message_id", "body", "created_at"}
    if not required.issubset(message_columns):
        raise RuntimeError("Legacy messages table has an unexpected schema; source data was left untouched")

    has_reactions = "message_reactions" in tables
    with primary_engine.begin() as connection:
        connection.execute(text("""
            CREATE TABLE IF NOT EXISTS fixer_data_migrations (
                migration_key VARCHAR(100) PRIMARY KEY,
                completed_at VARCHAR(40) NOT NULL,
                migrated_messages INTEGER NOT NULL,
                migrated_reactions INTEGER NOT NULL
            )
        """))
        completed = connection.execute(
            text("SELECT migration_key FROM fixer_data_migrations WHERE migration_key = :key"),
            {"key": MIGRATION_KEY},
        ).first()
        if completed:
            return {"status": "already_completed", "messages_migrated": 0, "reactions_migrated": 0}

    message_select = "SELECT id, conversation_id, sender_user_id, client_message_id, body, created_at"
    for optional in ("edited_at", "deleted_at", "delivered_at", "read_at"):
        message_select += f", {optional}" if optional in message_columns else f", NULL AS {optional}"
    message_select += " FROM messages"
    with primary_engine.connect() as connection:
        legacy_messages = connection.execute(text(message_select)).mappings().all()
        legacy_reactions = (
            connection.execute(text("SELECT message_id, user_id, emoji, created_at FROM message_reactions")).mappings().all()
            if has_reactions else []
        )
        conversations = {
            row["id"]: (row["storage_shard"] or "s0")
            for row in connection.execute(text("SELECT id, storage_shard FROM conversations")).mappings().all()
        }

    if not legacy_messages:
        with primary_engine.begin() as connection:
            if has_reactions:
                connection.execute(text("DELETE FROM message_reactions"))
            connection.execute(text("DELETE FROM messages"))
            connection.execute(text("""
                INSERT INTO fixer_data_migrations
                    (migration_key, completed_at, migrated_messages, migrated_reactions)
                VALUES (:key, :completed, 0, 0)
            """), {"key": MIGRATION_KEY, "completed": datetime.now(timezone.utc).isoformat()})
        return {"status": "completed_empty", "messages_migrated": 0, "reactions_migrated": 0}

    configured = set(shard_ids())
    if not configured:
        raise RuntimeError("No message shards are configured; legacy chat data was left untouched")

    now = datetime.now(timezone.utc)
    id_map: dict[str, str | None] = {}
    shard_for_message: dict[str, str] = {}
    messages_by_shard: dict[str, list[dict]] = {}
    for row in legacy_messages:
        conversation_id = row["conversation_id"]
        shard_id = conversations.get(conversation_id, "s0")
        if shard_id not in configured:
            raise RuntimeError(
                f"Legacy conversation {conversation_id} points to unavailable shard {shard_id}; source data was left untouched"
            )
        if shard_uses_primary(shard_id):
            raise RuntimeError(
                "Legacy message migration requires message shards separate from the metadata database; source data was left untouched"
            )
        old_id = str(row["id"])
        created_at = _as_utc(row["created_at"])
        if created_at + timedelta(days=20) <= now:
            id_map[old_id] = None
            continue
        new_id = f"{shard_id}_{old_id}"
        id_map[old_id] = new_id
        shard_for_message[old_id] = shard_id
        messages_by_shard.setdefault(shard_id, []).append({
            "id": new_id,
            "conversation_id": conversation_id,
            "sender_user_id": row["sender_user_id"],
            "client_message_id": row["client_message_id"],
            "body": row["body"],
            "created_at": created_at,
            "expires_at": created_at + timedelta(days=20),
            "edited_at": _as_utc(row["edited_at"]) if row["edited_at"] else None,
            "deleted_at": _as_utc(row["deleted_at"]) if row["deleted_at"] else None,
            "delivered_at": _as_utc(row["delivered_at"]) if row["delivered_at"] else None,
            "read_at": _as_utc(row["read_at"]) if row["read_at"] else None,
        })

    reactions_by_shard: dict[str, list[dict]] = {}
    for row in legacy_reactions:
        old_message_id = str(row["message_id"])
        new_message_id = id_map.get(old_message_id)
        shard_id = shard_for_message.get(old_message_id)
        if new_message_id is None or shard_id is None:
            continue
        reactions_by_shard.setdefault(shard_id, []).append({
            "message_id": new_message_id,
            "user_id": row["user_id"],
            "emoji": row["emoji"],
            "created_at": _as_utc(row["created_at"]) if row["created_at"] else now,
        })

    # Copy idempotently. A retry after a process restart reuses deterministic IDs.
    for shard_id, rows in messages_by_shard.items():
        with shard_session(shard_id) as shard_db:
            for row in rows:
                existing = shard_db.get(Message, row["id"])
                if existing is not None:
                    if (existing.conversation_id != row["conversation_id"]
                            or existing.sender_user_id != row["sender_user_id"]
                            or existing.body != row["body"]):
                        raise RuntimeError("A target message ID conflicts with legacy data; source rows were retained")
                    continue
                shard_db.add(Message(**row))
            shard_db.commit()

    for shard_id, rows in reactions_by_shard.items():
        with shard_session(shard_id) as shard_db:
            for row in rows:
                existing = shard_db.scalar(select(MessageReaction.id).where(
                    MessageReaction.message_id == row["message_id"],
                    MessageReaction.user_id == row["user_id"],
                    MessageReaction.emoji == row["emoji"],
                ))
                if existing is None:
                    shard_db.add(MessageReaction(**row))
            shard_db.commit()

    # Verify every unexpired source message and every eligible reaction before deletion.
    expected_reactions: dict[str, int] = {}
    for row in reactions_by_shard.values():
        for reaction in row:
            expected_reactions[reaction["message_id"]] = expected_reactions.get(reaction["message_id"], 0) + 1
    for shard_id, rows in messages_by_shard.items():
        with shard_session(shard_id) as shard_db:
            for row in rows:
                target = shard_db.get(Message, row["id"])
                if target is None or target.body != row["body"] or target.sender_user_id != row["sender_user_id"]:
                    raise RuntimeError("Legacy message verification failed; source rows were retained")
                actual_reactions = shard_db.scalar(select(func.count(MessageReaction.id)).where(
                    MessageReaction.message_id == row["id"]
                )) or 0
                if actual_reactions < expected_reactions.get(row["id"], 0):
                    raise RuntimeError("Legacy reaction verification failed; source rows were retained")

    migrated_messages = sum(len(rows) for rows in messages_by_shard.values())
    migrated_reactions = sum(len(rows) for rows in reactions_by_shard.values())
    with primary_engine.begin() as connection:
        if has_reactions:
            connection.execute(text("DELETE FROM message_reactions"))
        connection.execute(text("DELETE FROM messages"))
        connection.execute(text("""
            INSERT INTO fixer_data_migrations
                (migration_key, completed_at, migrated_messages, migrated_reactions)
            VALUES (:key, :completed, :messages, :reactions)
        """), {
            "key": MIGRATION_KEY,
            "completed": datetime.now(timezone.utc).isoformat(),
            "messages": migrated_messages,
            "reactions": migrated_reactions,
        })

    return {
        "status": "completed",
        "messages_migrated": migrated_messages,
        "reactions_migrated": migrated_reactions,
        "expired_messages_removed": len(legacy_messages) - migrated_messages,
    }
