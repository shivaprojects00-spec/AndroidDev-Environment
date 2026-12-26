"""Run the FIXER 20-day rolling message-retention cleanup."""
import json
from datetime import datetime, timezone

from sqlalchemy import delete, select

from app.database import SessionLocal
from app.models import AuthChallenge
from app.shard_models import Message, MessageReaction
from app.storage import shard_ids, shard_session


def cleanup_expired_messages(batch_size: int = 500, now: datetime | None = None) -> dict:
    if batch_size < 1 or batch_size > 5000:
        raise ValueError("batch_size must be between 1 and 5000")
    cutoff = now or datetime.now(timezone.utc)
    removed_messages = 0
    removed_reactions = 0
    by_shard = {}

    for shard_id in shard_ids():
        shard_messages = 0
        shard_reactions = 0
        try:
            while True:
                with shard_session(shard_id) as db:
                    expired_ids = db.scalars(
                        select(Message.id)
                        .where(Message.expires_at <= cutoff)
                        .order_by(Message.expires_at, Message.id)
                        .limit(batch_size)
                    ).all()
                    if not expired_ids:
                        break
                    reaction_result = db.execute(
                        delete(MessageReaction).where(MessageReaction.message_id.in_(expired_ids))
                    )
                    message_result = db.execute(
                        delete(Message).where(Message.id.in_(expired_ids))
                    )
                    db.commit()
                    shard_reactions += max(reaction_result.rowcount or 0, 0)
                    shard_messages += max(message_result.rowcount or 0, 0)
            by_shard[shard_id] = {
                "available": True,
                "messages_deleted": shard_messages,
                "reactions_deleted": shard_reactions,
            }
        except Exception as exc:
            by_shard[shard_id] = {
                "available": False,
                "messages_deleted": shard_messages,
                "reactions_deleted": shard_reactions,
                "error": type(exc).__name__,
            }
        removed_messages += shard_messages
        removed_reactions += shard_reactions

    with SessionLocal() as db:
        db.execute(delete(AuthChallenge).where(
            (AuthChallenge.expires_at <= cutoff) | (AuthChallenge.consumed_at.is_not(None))
        ))
        db.commit()

    return {
        "cutoff": cutoff.isoformat(),
        "messages_deleted": removed_messages,
        "reactions_deleted": removed_reactions,
        "shards": by_shard,
        "shards_failed": [key for key, value in by_shard.items() if not value.get("available", False)],
    }


def main() -> None:
    print(json.dumps(cleanup_expired_messages(), sort_keys=True))


if __name__ == "__main__":
    main()
