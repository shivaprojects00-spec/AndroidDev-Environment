"""Non-replicating message sharding across independent PostgreSQL databases.

Each conversation is assigned to exactly one shard and stays there. Adding shards
only affects newly-created conversations; existing conversations never move.
"""
import hashlib
import json
import os
import re
from uuid import uuid4

from sqlalchemy import create_engine, text
from sqlalchemy.orm import sessionmaker

from app.database import DATABASE_URL, engine as primary_engine
from app.shard_models import ShardBase


_SHARD_ID = re.compile(r"^[a-z][a-z0-9]{0,15}$")


def _normalize_url(url: str) -> str:
    if url.startswith("postgres://"):
        return "postgresql+psycopg://" + url[len("postgres://"):]
    if url.startswith("postgresql://"):
        return "postgresql+psycopg://" + url[len("postgresql://"):]
    return url


def _load_urls() -> dict[str, str]:
    raw = os.getenv("FIXER_MESSAGE_SHARDS", "").strip()
    if not raw:
        return {"s0": DATABASE_URL}
    try:
        value = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise RuntimeError("FIXER_MESSAGE_SHARDS must be a JSON object of shard IDs to PostgreSQL URLs") from exc
    if not isinstance(value, dict) or not value:
        raise RuntimeError("FIXER_MESSAGE_SHARDS must be a non-empty JSON object")
    result: dict[str, str] = {}
    for shard_id, url in value.items():
        if not isinstance(shard_id, str) or not _SHARD_ID.fullmatch(shard_id):
            raise RuntimeError(f"Invalid message shard ID: {shard_id!r}")
        if not isinstance(url, str) or not url.strip():
            raise RuntimeError(f"Missing database URL for message shard {shard_id}")
        result[shard_id] = _normalize_url(url.strip())
    return result


_URLS = _load_urls()
_ENGINES = {}
_SESSIONS = {}
for _shard_id, _url in _URLS.items():
    if _shard_id == "s0" and _url == DATABASE_URL:
        _engine = primary_engine
    else:
        _options = {"pool_pre_ping": True, "pool_size": 2, "max_overflow": 1, "pool_recycle": 300}
        if _url.startswith("sqlite"):
            _options["connect_args"] = {"check_same_thread": False}
        _engine = create_engine(_url, **_options)
    _ENGINES[_shard_id] = _engine
    _SESSIONS[_shard_id] = sessionmaker(bind=_engine, autoflush=False, autocommit=False)


def shard_ids() -> tuple[str, ...]:
    return tuple(_ENGINES.keys())


def shard_session(shard_id: str):
    factory = _SESSIONS.get(shard_id)
    if factory is None:
        raise KeyError(f"Unknown FIXER message shard: {shard_id}")
    return factory()


def shard_engine(shard_id: str):
    engine = _ENGINES.get(shard_id)
    if engine is None:
        raise KeyError(f"Unknown FIXER message shard: {shard_id}")
    return engine


def init_message_shards() -> None:
    for configured_engine in _ENGINES.values():
        ShardBase.metadata.create_all(bind=configured_engine)


def check_message_shards() -> dict[str, bool]:
    status: dict[str, bool] = {}
    for shard_id, configured_engine in _ENGINES.items():
        try:
            with configured_engine.connect() as connection:
                connection.execute(text("SELECT 1"))
            status[shard_id] = True
        except Exception:
            status[shard_id] = False
    return status


def select_shard_id(conversation_id: str, candidates: list[str] | tuple[str, ...] | None = None) -> str:
    available = tuple(candidates or shard_ids())
    if not available:
        raise RuntimeError("No FIXER message storage shards are configured")
    digest = hashlib.sha256(conversation_id.encode("utf-8")).digest()
    slot = int.from_bytes(digest[:8], "big") % len(available)
    return available[slot]


def new_message_id(shard_id: str) -> str:
    if shard_id not in _ENGINES:
        raise KeyError(f"Unknown FIXER message shard: {shard_id}")
    return f"{shard_id}_{uuid4()}"


def shard_id_from_message_id(message_id: str) -> str | None:
    prefix, separator, _ = message_id.partition("_")
    if separator and prefix in _ENGINES:
        return prefix
    # Compatibility for pre-sharding message IDs from the original single database.
    return "s0" if "s0" in _ENGINES else None


def get_shard_storage_stats() -> dict[str, dict]:
    """Return per-shard health and logical database size without copying records."""
    limit = int(os.getenv("FIXER_MESSAGE_SHARD_LIMIT_BYTES", "900000000"))
    stats: dict[str, dict] = {}
    for shard_id, configured_engine in _ENGINES.items():
        try:
            with configured_engine.connect() as connection:
                connection.execute(text("SELECT 1"))
                if configured_engine.dialect.name == "postgresql":
                    size = int(connection.execute(text("SELECT pg_database_size(current_database())")).scalar() or 0)
                elif configured_engine.dialect.name == "sqlite":
                    page_count = int(connection.execute(text("PRAGMA page_count")).scalar() or 0)
                    page_size = int(connection.execute(text("PRAGMA page_size")).scalar() or 0)
                    size = page_count * page_size
                else:
                    size = 0
            stats[shard_id] = {
                "available": True,
                "storage_bytes": size,
                "limit_bytes": limit,
                "accepting_new_conversations": size < int(limit * 0.85),
            }
        except Exception:
            stats[shard_id] = {
                "available": False,
                "storage_bytes": None,
                "limit_bytes": limit,
                "accepting_new_conversations": False,
            }
    return stats


def get_available_shard_ids() -> list[str]:
    """Only allocate new conversations to healthy shards below the 85% threshold."""
    return [
        shard_id for shard_id, values in get_shard_storage_stats().items()
        if values["available"] and values["accepting_new_conversations"]
    ]
