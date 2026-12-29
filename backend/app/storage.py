"""Non-replicating message sharding across independent PostgreSQL databases.

A conversation is pinned to one shard. New shards receive new conversations only;
existing records are never copied or silently moved.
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
        # Keep local message rows separate from legacy account databases during upgrades.
        if DATABASE_URL.startswith("sqlite"):
            return {"s0": "sqlite:///./fixer-messages.db"}
        return {"s0": DATABASE_URL}
    try:
        value = json.loads(raw)
    except json.JSONDecodeError as exc:
        raise RuntimeError("FIXER_MESSAGE_SHARDS must be a JSON object mapping shard IDs to database URLs") from exc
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
_INITIALIZED: set[str] = set()

for _shard_id, _url in _URLS.items():
    if _shard_id == "s0" and _url == DATABASE_URL:
        _engine = primary_engine
    else:
        _options = {
            "pool_pre_ping": True,
            "pool_size": 2,
            "max_overflow": 1,
            "pool_recycle": 300,
        }
        if _url.startswith("sqlite"):
            _options["connect_args"] = {"check_same_thread": False}
        _engine = create_engine(_url, **_options)
    _ENGINES[_shard_id] = _engine
    _SESSIONS[_shard_id] = sessionmaker(bind=_engine, autoflush=False, autocommit=False)


def shard_ids() -> tuple[str, ...]:
    return tuple(_ENGINES.keys())


def shard_uses_primary(shard_id: str) -> bool:
    """Return whether a message shard shares the metadata database engine."""
    return _ENGINES.get(shard_id) is primary_engine


def shard_session(shard_id: str):
    factory = _SESSIONS.get(shard_id)
    if factory is None:
        raise KeyError(f"Unknown FIXER message shard: {shard_id}")
    # Initialize only the shard actually used; do not wake every serverless DB.
    if shard_id not in _INITIALIZED:
        ShardBase.metadata.create_all(bind=_ENGINES[shard_id])
        _INITIALIZED.add(shard_id)
    return factory()


def init_message_shards() -> None:
    """Explicit setup helper for tests and one-time provisioning."""
    for shard_id, configured_engine in _ENGINES.items():
        ShardBase.metadata.create_all(bind=configured_engine)
        _INITIALIZED.add(shard_id)


def get_shard_storage_stat(shard_id: str) -> dict:
    limit = int(os.getenv("FIXER_MESSAGE_SHARD_LIMIT_BYTES", "900000000"))
    configured_engine = _ENGINES.get(shard_id)
    if configured_engine is None:
        return {
            "available": False,
            "storage_bytes": None,
            "limit_bytes": limit,
            "accepting_new_conversations": False,
        }
    try:
        with configured_engine.connect() as connection:
            connection.execute(text("SELECT 1"))
            if configured_engine.dialect.name == "postgresql":
                size = int(connection.execute(
                    text("SELECT pg_database_size(current_database())")
                ).scalar() or 0)
            elif configured_engine.dialect.name == "sqlite":
                page_count = int(connection.execute(text("PRAGMA page_count")).scalar() or 0)
                page_size = int(connection.execute(text("PRAGMA page_size")).scalar() or 0)
                size = page_count * page_size
            else:
                size = 0
        return {
            "available": True,
            "storage_bytes": size,
            "limit_bytes": limit,
            "accepting_new_conversations": size < int(limit * 0.85),
        }
    except Exception:
        return {
            "available": False,
            "storage_bytes": None,
            "limit_bytes": limit,
            "accepting_new_conversations": False,
        }


def choose_shard_for_new_conversation(conversation_id: str) -> str | None:
    """Rendezvous-hash allocation; probe only until one healthy shard is found."""
    ranked = sorted(
        shard_ids(),
        key=lambda shard_id: hashlib.sha256(
            f"{conversation_id}:{shard_id}".encode("utf-8")
        ).digest(),
        reverse=True,
    )
    for shard_id in ranked:
        stat = get_shard_storage_stat(shard_id)
        if stat["available"] and stat["accepting_new_conversations"]:
            return shard_id
    return None


def select_shard_id(conversation_id: str, candidates=None) -> str:
    """Deterministic routing helper used by tests and maintenance tools."""
    available = tuple(candidates or shard_ids())
    if not available:
        raise RuntimeError("No FIXER message storage shards are configured")
    digest = hashlib.sha256(conversation_id.encode("utf-8")).digest()
    return available[int.from_bytes(digest[:8], "big") % len(available)]


def new_message_id(shard_id: str) -> str:
    if shard_id not in _ENGINES:
        raise KeyError(f"Unknown FIXER message shard: {shard_id}")
    return f"{shard_id}_{uuid4()}"


def shard_id_from_message_id(message_id: str) -> str | None:
    prefix, separator, _ = message_id.partition("_")
    if separator and prefix in _ENGINES:
        return prefix
    # Compatibility with old unprefixed IDs in the original single-database layout.
    return "s0" if "s0" in _ENGINES else None
