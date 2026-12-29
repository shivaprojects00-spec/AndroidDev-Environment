import json
from contextlib import asynccontextmanager
import asyncio
import logging
from datetime import datetime, timezone, timedelta
import secrets

from fastapi import BackgroundTasks, Depends, FastAPI, HTTPException, Query, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy import and_, delete, func, inspect, or_, select, text
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.database import Base, SessionLocal, engine, get_db
from app.models import AuthChallenge, Conversation, ConversationMember, DeviceCredential, User, UserBlock, UserReport, UserPrivacy
from app.shard_models import Message, MessageReaction
from app.storage import choose_shard_for_new_conversation, get_shard_storage_stat, new_message_id, shard_id_from_message_id, shard_session, shard_ids
from app.schemas import AccountChallengeIn, AccountRegisterIn, AccountUpdateIn, PasswordLoginIn, ForgotPasswordIn, ConversationCreateIn, DeviceChallengeIn, DeviceProofIn, DeviceRecoverIn, MessageCreateIn, PushTokenIn, MessageEditIn, ReactionIn, ReportIn, ProfileUpdateIn, PasswordChangeIn, PrivacySettingsIn
from app.security import create_access_token, decode_access_claims, device_fingerprint, hash_secret, new_recovery_key, validate_device_public_key, verify_device_signature, verify_secret
from app.push import send_fcm_notification
from app.cleanup import cleanup_expired_messages
from app.legacy_migration import migrate_legacy_messages

async def _retention_worker():
    logger = logging.getLogger("fixer.retention")
    while True:
        try:
            result = await asyncio.to_thread(cleanup_expired_messages)
            logger.info("FIXER retention cleanup: %s", result)
        except Exception:
            logger.exception("FIXER retention cleanup failed; next cycle will retry")
        await asyncio.sleep(900)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    # MVP bootstrap only. Replace with reviewed, versioned migrations before production.
    Base.metadata.create_all(bind=engine)
    # Additive compatibility migration for databases created before push-token support.
    inspector = inspect(engine)
    tables = set(inspector.get_table_names())
    if "device_credentials" in tables:
        columns = {column["name"] for column in inspector.get_columns("device_credentials")}
        if "push_token" not in columns:
            with engine.begin() as connection:
                connection.execute(text("ALTER TABLE device_credentials ADD COLUMN push_token VARCHAR(512)"))
        # A single phone can now keep multiple account sessions on the same device.
        # Upgrade the old globally-unique device fingerprint constraint on PostgreSQL.
        if engine.dialect.name == "postgresql":
            unique_constraints = inspector.get_unique_constraints("device_credentials")
            old_constraint = next((item.get("name") for item in unique_constraints
                                   if item.get("name") == "uq_device_fingerprint"), None)
            with engine.begin() as connection:
                if old_constraint:
                    connection.execute(text("ALTER TABLE device_credentials DROP CONSTRAINT uq_device_fingerprint"))
                connection.execute(text(
                    "CREATE UNIQUE INDEX IF NOT EXISTS uq_device_user_fingerprint "
                    "ON device_credentials (user_id, fingerprint)"
                ))
    if "conversations" in tables:
        columns = {column["name"] for column in inspector.get_columns("conversations")}
        if "storage_shard" not in columns:
            with engine.begin() as connection:
                connection.execute(text("ALTER TABLE conversations ADD COLUMN storage_shard VARCHAR(16) NOT NULL DEFAULT 's0'"))
    if "conversation_members" in tables:
        columns = {column["name"] for column in inspector.get_columns("conversation_members")}
        if "archived_at" not in columns:
            column_type = "TIMESTAMP WITH TIME ZONE" if engine.dialect.name == "postgresql" else "DATETIME"
            with engine.begin() as connection:
                connection.execute(text(f"ALTER TABLE conversation_members ADD COLUMN archived_at {column_type}"))
    if "users" in tables:
        columns = {column["name"] for column in inspector.get_columns("users")}
        with engine.begin() as connection:
            if "phone_number" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN phone_number VARCHAR(24)"))
            if "phone_normalized" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN phone_normalized VARCHAR(24)"))
            if "email" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN email VARCHAR(254)"))
            if "email_normalized" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN email_normalized VARCHAR(254)"))
            # Phone numbers may own up to three accounts; keep a non-unique lookup index.
            connection.execute(text("DROP INDEX IF EXISTS ix_users_phone_normalized"))
            connection.execute(text("CREATE INDEX IF NOT EXISTS ix_users_phone_normalized ON users (phone_normalized)"))
            connection.execute(text("CREATE UNIQUE INDEX IF NOT EXISTS ix_users_email_normalized ON users (email_normalized)"))
    if "users" in tables:
        columns = {column["name"] for column in inspector.get_columns("users")}
        with engine.begin() as connection:
            if "display_name" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN display_name VARCHAR(48)"))
            if "bio" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN bio VARCHAR(160) NOT NULL DEFAULT ''"))
            if "profile_photo_data" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN profile_photo_data TEXT"))
            if "profile_photo_mime" not in columns:
                connection.execute(text("ALTER TABLE users ADD COLUMN profile_photo_mime VARCHAR(32)"))
    migration_result = migrate_legacy_messages()
    logging.getLogger("fixer.migrations").warning("FIXER legacy chat migration: %s", migration_result)
    retention_task = asyncio.create_task(_retention_worker())
    try:
        yield
    finally:
        retention_task.cancel()
        try:
            await retention_task
        except asyncio.CancelledError:
            pass


app = FastAPI(title="FIXER API", description="Account and messaging API for FIXER.", version="0.2.0", lifespan=lifespan)
app.add_middleware(CORSMiddleware, allow_origins=["https://fixer-preview.onrender.com"], allow_credentials=False, allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"], allow_headers=["Authorization", "Content-Type"])
bearer = HTTPBearer(auto_error=False)

class ConnectionManager:
    """In-process WebSocket fan-out for the single-instance MVP."""
    def __init__(self):
        self.connections: dict[str, set[WebSocket]] = {}

    async def connect(self, user_id: str, websocket: WebSocket, subprotocol: str | None = None) -> None:
        await websocket.accept(subprotocol=subprotocol)
        self.connections.setdefault(user_id, set()).add(websocket)

    def disconnect(self, user_id: str, websocket: WebSocket) -> None:
        sockets = self.connections.get(user_id)
        if sockets is not None:
            sockets.discard(websocket)
            if not sockets:
                self.connections.pop(user_id, None)

    async def send_user(self, user_id: str, event: dict) -> None:
        for socket in list(self.connections.get(user_id, set())):
            try:
                await socket.send_json(event)
            except Exception:
                self.disconnect(user_id, socket)

    async def broadcast_message(self, db: Session, conversation_id: str, message: Message) -> None:
        recipients = db.scalars(select(ConversationMember.user_id).where(
            ConversationMember.conversation_id == conversation_id,
            ConversationMember.user_id != message.sender_user_id,
        )).all()
        event = {"type": "message.new", "message": serialize_message(message)}
        for user_id in recipients:
            await self.send_user(user_id, event)

    async def broadcast_typing(self, db: Session, conversation_id: str, user_id: str, active: bool) -> None:
        recipients = db.scalars(select(ConversationMember.user_id).where(
            ConversationMember.conversation_id == conversation_id,
            ConversationMember.user_id != user_id,
        )).all()
        sender = db.get(User, user_id)
        event = {
            "type": "typing",
            "conversation_id": conversation_id,
            "user_id": user_id,
            "username": sender.username if sender else "",
            "active": active,
            "expires_in_ms": 5000,
        }
        for recipient_id in recipients:
            await self.send_user(recipient_id, event)

connections = ConnectionManager()


def current_user(credentials: HTTPAuthorizationCredentials | None = Depends(bearer), db: Session = Depends(get_db)) -> User:
    if credentials is None:
        raise HTTPException(status_code=401, detail="Authentication required")
    claims = decode_access_claims(credentials.credentials)
    if not claims:
        raise HTTPException(status_code=401, detail="Invalid or expired session")
    user = db.get(User, claims["sub"])
    device = db.scalar(select(DeviceCredential).where(
        DeviceCredential.user_id == claims["sub"],
        DeviceCredential.fingerprint == claims["device"],
        DeviceCredential.revoked_at.is_(None)))
    if user is None or not user.is_active or device is None:
        raise HTTPException(status_code=401, detail="Account or device session unavailable")
    return user


def member_or_404(db: Session, conversation_id: str, user_id: str) -> None:
    member_id = db.scalar(select(ConversationMember.id).where(
        ConversationMember.conversation_id == conversation_id,
        ConversationMember.user_id == user_id,
    ))
    if member_id is None:
        raise HTTPException(status_code=404, detail="Conversation not found")


def blocked_either_way(db: Session, first: str, second: str) -> bool:
    return db.scalar(select(UserBlock.id).where(or_(
        and_(UserBlock.blocker_id == first, UserBlock.blocked_id == second),
        and_(UserBlock.blocker_id == second, UserBlock.blocked_id == first),
    ))) is not None


def message_is_expired(message: Message) -> bool:
    expires = message.expires_at
    if expires.tzinfo is None:
        expires = expires.replace(tzinfo=timezone.utc)
    return expires <= datetime.now(timezone.utc)


def serialize_message(message: Message) -> dict:
    return {
        "id": message.id, "conversation_id": message.conversation_id,
        "sender_user_id": message.sender_user_id, "client_message_id": message.client_message_id,
        "body": "" if message.deleted_at else message.body,
        "created_at": message.created_at.isoformat(),
        "edited_at": message.edited_at.isoformat() if message.edited_at else None,
        "deleted": message.deleted_at is not None,
        "delivered_at": message.delivered_at.isoformat() if message.delivered_at else None,
        "read_at": message.read_at.isoformat() if message.read_at else None,
    }


@app.get("/health")
def health(db: Session = Depends(get_db)):
    try:
        db.execute(text("SELECT 1"))
    except Exception:
        raise HTTPException(status_code=503, detail="Primary metadata database unavailable")
    return {
        "status": "ok",
        "service": "fixer-api",
        "storage": {"primary": "ok", "message_shards_configured": list(shard_ids())},
        "retention_days": 20,
    }



def _challenge_message(challenge: AuthChallenge) -> str:
    fingerprint = device_fingerprint(challenge.public_key)
    return "|".join(("FIXER-AUTH", challenge.purpose, challenge.id, challenge.nonce,
                     challenge.username_normalized, fingerprint))


def _get_valid_challenge(db: Session, challenge_id: str, purpose: str) -> AuthChallenge:
    challenge = db.get(AuthChallenge, challenge_id)
    now = datetime.now(timezone.utc)
    if challenge is None or challenge.purpose != purpose or challenge.consumed_at is not None:
        raise HTTPException(status_code=401, detail="Authentication challenge is invalid or already used")
    expires = challenge.expires_at
    if expires.tzinfo is None:
        expires = expires.replace(tzinfo=timezone.utc)
    if expires <= now:
        raise HTTPException(status_code=401, detail="Authentication challenge expired")
    return challenge


@app.post("/auth/challenge/{purpose}")
def create_device_challenge(purpose: str, payload: DeviceChallengeIn, db: Session = Depends(get_db)):
    if purpose not in {"register", "login", "recover"}:
        raise HTTPException(status_code=404, detail="Unknown authentication purpose")
    normalized = payload.username.casefold()
    if not validate_device_public_key(payload.public_key):
        raise HTTPException(status_code=422, detail="A valid P-256 Android device public key is required")
    fingerprint = device_fingerprint(payload.public_key)
    now = datetime.now(timezone.utc)
    db.execute(delete(AuthChallenge).where(AuthChallenge.expires_at <= now))
    pending_count = db.scalar(select(func.count(AuthChallenge.id)).where(
        AuthChallenge.username_normalized == normalized,
        AuthChallenge.consumed_at.is_(None), AuthChallenge.expires_at > now)) or 0
    if pending_count >= 5:
        raise HTTPException(status_code=429, detail="Too many pending challenges. Wait a moment and try again.")
    user = db.scalar(select(User).where(User.username_normalized == normalized))
    if purpose == "register" and user is not None:
        raise HTTPException(status_code=409, detail="Username is already taken")
    if purpose in {"login", "recover"} and (user is None or not user.is_active):
        raise HTTPException(status_code=404, detail="Account not found")
    if purpose == "login":
        device = db.scalar(select(DeviceCredential).where(
            DeviceCredential.user_id == user.id,
            DeviceCredential.fingerprint == fingerprint,
            DeviceCredential.revoked_at.is_(None)))
        if device is None:
            raise HTTPException(status_code=401, detail="This device is not registered to the account")
    challenge = AuthChallenge(
        username=payload.username,
        username_normalized=normalized,
        purpose=purpose,
        public_key=payload.public_key,
        nonce=secrets.token_urlsafe(32),
        expires_at=datetime.now(timezone.utc) + timedelta(minutes=2),
    )
    db.add(challenge)
    db.commit()
    return {"challenge_id": challenge.id, "challenge": _challenge_message(challenge),
            "expires_in_seconds": 120}




def _normalize_phone(value: str) -> str:
    return "".join(ch for ch in value if ch.isdigit() or ch == "+")


def _find_account(db: Session, identifier: str) -> User | None:
    value = identifier.strip()
    if "@" in value:
        return db.scalar(select(User).where(User.email_normalized == value.casefold()))
    phone = _normalize_phone(value)
    if len(phone) == 10 and phone.isdigit():
        phone = "+91" + phone
    user = db.scalar(select(User).where(User.phone_normalized == phone)) if len(phone.lstrip("+")) >= 8 else None
    return user or db.scalar(select(User).where(User.username_normalized == value.casefold()))


@app.post("/auth/password-challenge")
def password_login_challenge(payload: AccountChallengeIn, db: Session = Depends(get_db)):
    user = _find_account(db, payload.identifier)
    if user is None or not user.is_active:
        raise HTTPException(status_code=404, detail="Account not found")
    if not validate_device_public_key(payload.public_key):
        raise HTTPException(status_code=422, detail="A valid P-256 Android device public key is required")
    now = datetime.now(timezone.utc)
    db.execute(delete(AuthChallenge).where(AuthChallenge.expires_at <= now))
    pending_count = db.scalar(select(func.count(AuthChallenge.id)).where(
        AuthChallenge.username_normalized == user.username_normalized,
        AuthChallenge.consumed_at.is_(None), AuthChallenge.expires_at > now)) or 0
    recent_failures = db.scalar(select(func.count(AuthChallenge.id)).where(
        AuthChallenge.username_normalized == user.username_normalized,
        AuthChallenge.purpose == "password-login",
        AuthChallenge.consumed_at > now - timedelta(minutes=15))) or 0
    if pending_count >= 5 or recent_failures >= 10:
        raise HTTPException(status_code=429, detail="Too many sign-in attempts. Wait 15 minutes and try again.")
    challenge = AuthChallenge(
        username=user.username, username_normalized=user.username_normalized,
        purpose="password-login", public_key=payload.public_key,
        nonce=secrets.token_urlsafe(32), expires_at=now + timedelta(minutes=2))
    db.add(challenge)
    db.commit()
    return {"challenge_id": challenge.id, "challenge": _challenge_message(challenge), "expires_in_seconds": 120}


@app.post("/auth/register-account", status_code=201)
def register_account(payload: AccountRegisterIn, db: Session = Depends(get_db)):
    challenge = _get_valid_challenge(db, payload.challenge_id, "register")
    if not verify_device_signature(challenge.public_key, _challenge_message(challenge), payload.signature):
        raise HTTPException(status_code=401, detail="Device proof is invalid")
    phone = _normalize_phone(payload.phone_number)
    if len(phone) == 10 and phone.isdigit():
        phone = "+91" + phone
    email = payload.email.strip().casefold()
    phone_accounts = db.scalar(select(func.count(User.id)).where(User.phone_normalized == phone)) or 0
    if phone_accounts >= 3:
        raise HTTPException(status_code=409, detail="This mobile number has reached the three-account limit")
    if db.scalar(select(User.id).where(User.email_normalized == email)):
        raise HTTPException(status_code=409, detail="Email is already registered")
    recovery_key = new_recovery_key()
    user = User(username=challenge.username, username_normalized=challenge.username_normalized,
        phone_number=payload.phone_number, phone_normalized=phone,
        email=email, email_normalized=email,
        password_hash=hash_secret(payload.password), recovery_key_hash=hash_secret(recovery_key))
    db.add(user)
    try:
        db.flush()
        fingerprint = device_fingerprint(challenge.public_key)
        db.add(DeviceCredential(user_id=user.id, public_key=challenge.public_key, fingerprint=fingerprint))
        db.delete(challenge)
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status_code=409, detail="Username, phone number, or email is already registered")
    return {"user": {"id": user.id, "username": user.username},
        "access_token": create_access_token(user.id, fingerprint), "token_type": "bearer",
        "recovery_key": recovery_key, "recovery_key_notice": "Save this key for the Forgot Password screen."}


@app.post("/auth/password-login")
def password_login(payload: PasswordLoginIn, db: Session = Depends(get_db)):
    challenge = _get_valid_challenge(db, payload.challenge_id, "password-login")
    user = db.scalar(select(User).where(User.username_normalized == challenge.username_normalized))
    if user is None or not user.is_active or not verify_secret(payload.password, user.password_hash):
        challenge.consumed_at = datetime.now(timezone.utc)
        db.commit()
        raise HTTPException(status_code=401, detail="Invalid account details")
    if not verify_device_signature(challenge.public_key, _challenge_message(challenge), payload.signature):
        challenge.consumed_at = datetime.now(timezone.utc)
        db.commit()
        raise HTTPException(status_code=401, detail="Device proof is invalid")
    fingerprint = device_fingerprint(challenge.public_key)
    device = db.scalar(select(DeviceCredential).where(
        DeviceCredential.user_id == user.id, DeviceCredential.fingerprint == fingerprint))
    if device is None:
        db.add(DeviceCredential(user_id=user.id, public_key=challenge.public_key, fingerprint=fingerprint))
    elif device.revoked_at is not None or device.public_key != challenge.public_key:
        device.revoked_at = None
        device.public_key = challenge.public_key
    db.delete(challenge)
    db.commit()
    return {"access_token": create_access_token(user.id, fingerprint), "token_type": "bearer",
        "user": {"id": user.id, "username": user.username}}


@app.post("/auth/forgot-password")
def forgot_password(payload: ForgotPasswordIn, db: Session = Depends(get_db)):
    user = _find_account(db, payload.identifier)
    if user is None or not user.is_active or not verify_secret(payload.recovery_key, user.recovery_key_hash):
        raise HTTPException(status_code=401, detail="Invalid account identifier or recovery key")
    user.password_hash = hash_secret(payload.new_password)
    new_key = new_recovery_key()
    user.recovery_key_hash = hash_secret(new_key)
    now = datetime.now(timezone.utc)
    devices = db.scalars(select(DeviceCredential).where(
        DeviceCredential.user_id == user.id, DeviceCredential.revoked_at.is_(None))).all()
    for device in devices:
        device.revoked_at = now
    db.commit()
    return {"status": "password_reset", "recovery_key": new_key,
        "notice": "Password reset. Old devices were signed out. Save the rotated recovery key in this Forgot Password flow."}




@app.post("/auth/change-password")
def change_password(payload: PasswordChangeIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    if not verify_secret(payload.current_password, me.password_hash):
        raise HTTPException(status_code=401, detail="Current password is incorrect")
    if verify_secret(payload.new_password, me.password_hash):
        raise HTTPException(status_code=422, detail="Choose a password you have not used before")
    me.password_hash = hash_secret(payload.new_password)
    db.commit()
    return {"status": "password_changed"}


@app.put("/auth/account")
def update_account(payload: AccountUpdateIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    phone = _normalize_phone(payload.phone_number)
    email = payload.email.strip().casefold()
    phone_accounts = db.scalar(select(func.count(User.id)).where(User.phone_normalized == phone, User.id != me.id)) or 0
    email_owner = db.scalar(select(User.id).where(User.email_normalized == email, User.id != me.id))
    if phone_accounts >= 3 or email_owner:
        raise HTTPException(status_code=409, detail="Mobile number has reached its three-account limit or email is already in use")
    me.phone_number = payload.phone_number
    me.phone_normalized = phone
    me.email = email
    me.email_normalized = email
    me.password_hash = hash_secret(payload.password)
    db.commit()
    return {"status": "account_updated", "user": {"id": me.id, "username": me.username,
        "phone_number": me.phone_number, "email": me.email}}


@app.post("/auth/register-device", status_code=201)
def register_device(payload: DeviceProofIn, db: Session = Depends(get_db)):
    challenge = _get_valid_challenge(db, payload.challenge_id, "register")
    if not verify_device_signature(challenge.public_key, _challenge_message(challenge), payload.signature):
        raise HTTPException(status_code=401, detail="Device proof is invalid")
    recovery_key = new_recovery_key()
    user = User(
        username=challenge.username,
        username_normalized=challenge.username_normalized,
        # Legacy columns remain populated for compatibility with existing databases;
        # these random values are never accepted for authentication.
        password_hash=hash_secret(secrets.token_urlsafe(48)),
        recovery_key_hash=hash_secret(recovery_key),
    )
    db.add(user)
    try:
        db.flush()
        db.add(DeviceCredential(user_id=user.id, public_key=challenge.public_key,
                                fingerprint=device_fingerprint(challenge.public_key)))
        db.delete(challenge)
        db.commit()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status_code=409, detail="Username is already taken")
    db.refresh(user)
    return {"user": {"id": user.id, "username": user.username},
            "access_token": create_access_token(user.id, device_fingerprint(challenge.public_key)), "token_type": "bearer",
            "recovery_key": recovery_key,
            "recovery_key_notice": "Save this recovery key safely. It is shown only once."}


@app.post("/auth/login-device")
def login_device(payload: DeviceProofIn, db: Session = Depends(get_db)):
    challenge = _get_valid_challenge(db, payload.challenge_id, "login")
    if not verify_device_signature(challenge.public_key, _challenge_message(challenge), payload.signature):
        raise HTTPException(status_code=401, detail="Device proof is invalid")
    fingerprint = device_fingerprint(challenge.public_key)
    user = db.scalar(select(User).where(User.username_normalized == challenge.username_normalized))
    device = db.scalar(select(DeviceCredential).where(
        DeviceCredential.user_id == user.id,
        DeviceCredential.fingerprint == fingerprint,
        DeviceCredential.revoked_at.is_(None)))
    if device is None or device.public_key != challenge.public_key:
        raise HTTPException(status_code=401, detail="Device credential is not active")
    db.delete(challenge)
    db.commit()
    return {"access_token": create_access_token(user.id, fingerprint), "token_type": "bearer",
            "user": {"id": user.id, "username": user.username}}


@app.post("/auth/recover-device")
async def recover_device(payload: DeviceRecoverIn, db: Session = Depends(get_db)):
    challenge = _get_valid_challenge(db, payload.challenge_id, "recover")
    user = db.scalar(select(User).where(User.username_normalized == challenge.username_normalized))
    if user is None or not verify_secret(payload.recovery_key, user.recovery_key_hash):
        raise HTTPException(status_code=401, detail="Invalid username or recovery key")
    if not verify_device_signature(challenge.public_key, _challenge_message(challenge), payload.signature):
        raise HTTPException(status_code=401, detail="Device proof is invalid")
    now = datetime.now(timezone.utc)
    devices = db.scalars(select(DeviceCredential).where(
        DeviceCredential.user_id == user.id, DeviceCredential.revoked_at.is_(None))).all()
    for device in devices:
        device.revoked_at = now
    db.add(DeviceCredential(user_id=user.id, public_key=challenge.public_key,
                            fingerprint=device_fingerprint(challenge.public_key)))
    new_key = new_recovery_key()
    user.recovery_key_hash = hash_secret(new_key)
    db.delete(challenge)
    db.commit()
    await connections.send_user(user.id, {"type": "session.expired"})
    return {"status": "device_recovered", "recovery_key": new_key,
            "recovery_key_notice": "Old devices were revoked. Save this new recovery key.",
            "access_token": create_access_token(user.id, device_fingerprint(challenge.public_key)), "token_type": "bearer",
            "user": {"id": user.id, "username": user.username}}


@app.post("/auth/register")
def legacy_register_disabled():
    raise HTTPException(status_code=410, detail="Password authentication is disabled. Use device authentication.")


@app.post("/auth/login")
def legacy_login_disabled():
    raise HTTPException(status_code=410, detail="Password authentication is disabled. Use device authentication.")


@app.post("/auth/recover")
def legacy_recover_disabled():
    raise HTTPException(status_code=410, detail="Use device recovery with your one-time recovery key.")



@app.put("/devices/push-token")
def save_push_token(payload: PushTokenIn,
                    credentials: HTTPAuthorizationCredentials | None = Depends(bearer),
                    me: User = Depends(current_user), db: Session = Depends(get_db)):
    claims = decode_access_claims(credentials.credentials) if credentials else None
    if not claims:
        raise HTTPException(status_code=401, detail="Invalid or expired session")
    device = db.scalar(select(DeviceCredential).where(
        DeviceCredential.user_id == me.id,
        DeviceCredential.fingerprint == claims["device"],
        DeviceCredential.revoked_at.is_(None)))
    if device is None:
        raise HTTPException(status_code=401, detail="Device credential is not active")
    device.push_token = payload.token
    db.commit()
    return {"status": "push_token_saved"}


@app.delete("/devices/push-token")
def clear_push_token(credentials: HTTPAuthorizationCredentials | None = Depends(bearer),
                     me: User = Depends(current_user), db: Session = Depends(get_db)):
    claims = decode_access_claims(credentials.credentials) if credentials else None
    if not claims:
        raise HTTPException(status_code=401, detail="Invalid or expired session")
    device = db.scalar(select(DeviceCredential).where(
        DeviceCredential.user_id == me.id,
        DeviceCredential.fingerprint == claims["device"],
        DeviceCredential.revoked_at.is_(None)))
    if device is not None:
        device.push_token = None
        db.commit()
    return {"status": "push_token_cleared"}




def _privacy_values(db: Session, user_id: str) -> dict:
    settings = db.get(UserPrivacy, user_id)
    return {
        "profile_photo_visible": settings.profile_photo_visible if settings else True,
        "about_visible": settings.about_visible if settings else True,
        "read_receipts_enabled": settings.read_receipts_enabled if settings else True,
    }


@app.get("/users/me/privacy")
def get_my_privacy(me: User = Depends(current_user), db: Session = Depends(get_db)):
    return {"privacy": _privacy_values(db, me.id)}


@app.put("/users/me/privacy")
def update_my_privacy(payload: PrivacySettingsIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    settings = db.get(UserPrivacy, me.id)
    if settings is None:
        settings = UserPrivacy(user_id=me.id)
        db.add(settings)
    settings.profile_photo_visible = payload.profile_photo_visible
    settings.about_visible = payload.about_visible
    settings.read_receipts_enabled = payload.read_receipts_enabled
    db.commit()
    return {"privacy": _privacy_values(db, me.id)}


def _public_profile(user: User, include_photo: bool = True, viewer_id: str | None = None, db: Session | None = None) -> dict:
    visible = _privacy_values(db, user.id) if db is not None and viewer_id != user.id else {
        "profile_photo_visible": True, "about_visible": True, "read_receipts_enabled": True
    }
    photo_allowed = include_photo and visible["profile_photo_visible"]
    about_allowed = visible["about_visible"]
    return {
        "id": user.id,
        "username": user.username,
        "display_name": user.display_name or "",
        "bio": (user.bio or "") if about_allowed else "",
        "photo_data": user.profile_photo_data if photo_allowed else None,
        "photo_mime": user.profile_photo_mime if photo_allowed else None,
    }


@app.get("/users/me/profile")
def get_my_profile(me: User = Depends(current_user)):
    return {"profile": _public_profile(me)}


@app.put("/users/me/profile")
def update_my_profile(payload: ProfileUpdateIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    me.display_name = payload.display_name.strip() or None
    me.bio = payload.bio.strip()
    if payload.photo_data is not None:
        me.profile_photo_data = payload.photo_data
        me.profile_photo_mime = payload.photo_mime or "image/jpeg"
    db.commit()
    db.refresh(me)
    return {"profile": _public_profile(me)}


@app.delete("/users/me/profile/photo")
def remove_my_profile_photo(me: User = Depends(current_user), db: Session = Depends(get_db)):
    me.profile_photo_data = None
    me.profile_photo_mime = None
    db.commit()
    return {"status": "photo_removed"}


@app.get("/users/{username}/profile")
def get_public_profile(username: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    user = db.scalar(select(User).where(User.username_normalized == username.casefold(), User.is_active.is_(True)))
    if user is None:
        raise HTTPException(status_code=404, detail="Account not found")
    if user.id != me.id and blocked_either_way(db, me.id, user.id):
        raise HTTPException(status_code=404, detail="Account not found")
    return {"profile": _public_profile(user, viewer_id=me.id, db=db)}


@app.get("/users/search")
def search_users(q: str = Query(min_length=1, max_length=25), me: User = Depends(current_user), db: Session = Depends(get_db)):
    term = q.strip().removeprefix("@").casefold()
    if not term:
        return {"users": []}
    rows = db.scalars(select(User).where(
        User.is_active.is_(True), User.id != me.id,
        or_(User.username_normalized == term,
            User.username_normalized.startswith(term),
            User.username_normalized.contains(term, autoescape=True)),
    ).limit(50)).all()
    rows.sort(key=lambda row: (
        row.username_normalized != term,
        not row.username_normalized.startswith(term),
        row.username_normalized,
    ))
    return {"users": [{"id": row.id, "username": row.username, "display_name": row.display_name or "", "bio": (row.bio or "") if _privacy_values(db, row.id)["about_visible"] else "", "photo_data": row.profile_photo_data if _privacy_values(db, row.id)["profile_photo_visible"] else None, "photo_mime": row.profile_photo_mime if _privacy_values(db, row.id)["profile_photo_visible"] else None} for row in rows[:20]]}


@app.post("/conversations", status_code=201)
def create_conversation(payload: ConversationCreateIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    other = db.scalar(select(User).where(User.username_normalized == payload.username.casefold(), User.is_active.is_(True)))
    if other is None or other.id == me.id:
        raise HTTPException(status_code=404, detail="User not found")
    if blocked_either_way(db, me.id, other.id):
        raise HTTPException(status_code=403, detail="Conversation unavailable")
    mine = select(ConversationMember.conversation_id).where(ConversationMember.user_id == me.id)
    theirs = select(ConversationMember.conversation_id).where(ConversationMember.user_id == other.id)
    existing = db.scalar(select(Conversation.id).where(Conversation.is_group.is_(False),
        Conversation.id.in_(mine), Conversation.id.in_(theirs)))
    if existing:
        return {"conversation_id": existing, "created": False}
    conversation = Conversation(is_group=False)
    db.add(conversation)
    db.flush()
    selected_shard = choose_shard_for_new_conversation(conversation.id)
    if selected_shard is None:
        db.rollback()
        raise HTTPException(status_code=503, detail="All message storage shards are unavailable or near capacity")
    conversation.storage_shard = selected_shard
    try:
        with shard_session(selected_shard):
            pass
    except Exception:
        db.rollback()
        raise HTTPException(status_code=503, detail="Selected message storage shard could not be initialized")
    db.add_all([ConversationMember(conversation_id=conversation.id, user_id=me.id),
                ConversationMember(conversation_id=conversation.id, user_id=other.id)])
    db.commit()
    return {"conversation_id": conversation.id, "created": True}


@app.get("/conversations")
def list_conversations(archived: bool = Query(default=False), me: User = Depends(current_user), db: Session = Depends(get_db)):
    memberships = db.scalars(select(ConversationMember).where(ConversationMember.user_id == me.id)).all()
    results = []
    now = datetime.now(timezone.utc)
    for membership in memberships:
        is_archived = membership.archived_at is not None
        if archived != is_archived:
            continue
        conversation = db.get(Conversation, membership.conversation_id)
        if conversation is None:
            continue
        peers = db.scalars(select(User).join(ConversationMember, ConversationMember.user_id == User.id)
            .where(ConversationMember.conversation_id == conversation.id, User.id != me.id)).all()
        latest = None
        unread_count = 0
        storage_available = True
        try:
            with shard_session(conversation.storage_shard) as shard_db:
                latest = shard_db.scalar(select(Message).where(Message.conversation_id == conversation.id,
                    Message.expires_at > now)
                    .order_by(Message.created_at.desc(), Message.id.desc()).limit(1))
                unread_count = shard_db.scalar(select(func.count(Message.id)).where(
                    Message.conversation_id == conversation.id,
                    Message.sender_user_id != me.id,
                    Message.read_at.is_(None),
                    Message.expires_at > now,
                )) or 0
        except Exception:
            storage_available = False
        results.append({"conversation_id": conversation.id,
            "participants": [{"id": u.id, "username": u.username, "display_name": u.display_name or ""} for u in peers],
            "last_message": None if latest is None else serialize_message(latest),
            "unread_count": int(unread_count),
            "archived": is_archived,
            "storage_available": storage_available})
    results.sort(key=lambda item: (
        item["last_message"]["created_at"] if item["last_message"] else "",
        item["conversation_id"],
    ), reverse=True)
    return {"conversations": results}


@app.post("/conversations/{conversation_id}/archive")
def archive_conversation(conversation_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    membership = db.scalar(select(ConversationMember).where(
        ConversationMember.conversation_id == conversation_id,
        ConversationMember.user_id == me.id,
    ))
    if membership is None:
        raise HTTPException(status_code=404, detail="Conversation not found")
    membership.archived_at = datetime.now(timezone.utc)
    db.commit()
    return {"status": "archived", "conversation_id": conversation_id}


@app.delete("/conversations/{conversation_id}/archive")
def unarchive_conversation(conversation_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    membership = db.scalar(select(ConversationMember).where(
        ConversationMember.conversation_id == conversation_id,
        ConversationMember.user_id == me.id,
    ))
    if membership is None:
        raise HTTPException(status_code=404, detail="Conversation not found")
    membership.archived_at = None
    db.commit()
    return {"status": "unarchived", "conversation_id": conversation_id}


@app.post("/conversations/{conversation_id}/messages", status_code=201)
async def send_message(conversation_id: str, payload: MessageCreateIn, background_tasks: BackgroundTasks, me: User = Depends(current_user), db: Session = Depends(get_db)):
    conversation = db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="Conversation not found")
    member_or_404(db, conversation_id, me.id)
    peer_ids = db.scalars(select(ConversationMember.user_id).where(
        ConversationMember.conversation_id == conversation_id, ConversationMember.user_id != me.id)).all()
    if any(blocked_either_way(db, me.id, peer_id) for peer_id in peer_ids):
        raise HTTPException(status_code=403, detail="Messaging unavailable")
    try:
        with shard_session(conversation.storage_shard) as shard_db:
            existing = shard_db.scalar(select(Message).where(
                Message.conversation_id == conversation_id,
                Message.sender_user_id == me.id,
                Message.client_message_id == payload.client_message_id))
            if existing:
                if message_is_expired(existing):
                    shard_db.execute(delete(MessageReaction).where(MessageReaction.message_id == existing.id))
                    shard_db.delete(existing)
                    shard_db.commit()
                else:
                    if existing.body != payload.body:
                        raise HTTPException(status_code=409, detail="Client message ID was already used")
                    return {"message": serialize_message(existing), "duplicate": True}
            shard_capacity = get_shard_storage_stat(conversation.storage_shard)
            if not shard_capacity or not shard_capacity["available"]:
                raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable; the app can retry safely")
            if shard_capacity["storage_bytes"] >= int(shard_capacity["limit_bytes"] * 0.95):
                raise HTTPException(status_code=507, detail="Message storage is near its configured limit; the app will keep the message queued for retry")
            message = Message(
                id=new_message_id(conversation.storage_shard),
                conversation_id=conversation_id,
                sender_user_id=me.id,
                client_message_id=payload.client_message_id,
                body=payload.body,
                expires_at=datetime.now(timezone.utc) + timedelta(days=20),
            )
            shard_db.add(message)
            try:
                shard_db.commit()
            except IntegrityError:
                shard_db.rollback()
                existing = shard_db.scalar(select(Message).where(
                    Message.conversation_id == conversation_id,
                    Message.sender_user_id == me.id,
                    Message.client_message_id == payload.client_message_id))
                if existing and existing.body == payload.body:
                    return {"message": serialize_message(existing), "duplicate": True}
                raise HTTPException(status_code=409, detail="Message ID conflict")
            shard_db.refresh(message)
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="This conversation's storage shard is temporarily unavailable; the app can retry safely")
    await connections.broadcast_message(db, conversation_id, message)
    device_rows = db.scalars(select(DeviceCredential).where(
        DeviceCredential.user_id.in_(peer_ids),
        DeviceCredential.revoked_at.is_(None),
        DeviceCredential.push_token.is_not(None))).all() if peer_ids else []
    for device in device_rows:
        if device.push_token:
            background_tasks.add_task(
                send_fcm_notification, device.push_token, me.username, message.body, conversation_id
            )
    return {"message": serialize_message(message), "duplicate": False}


@app.get("/conversations/{conversation_id}/messages")
def get_messages(conversation_id: str, before: str | None = None, before_id: str | None = None,
    limit: int = Query(default=50, ge=1, le=100), me: User = Depends(current_user), db: Session = Depends(get_db)):
    conversation = db.get(Conversation, conversation_id)
    if conversation is None:
        raise HTTPException(status_code=404, detail="Conversation not found")
    member_or_404(db, conversation_id, me.id)
    now = datetime.now(timezone.utc)
    query = select(Message).where(Message.conversation_id == conversation_id, Message.expires_at > now)
    try:
        with shard_session(conversation.storage_shard) as shard_db:
            if before_id:
                cursor_message = shard_db.get(Message, before_id)
                if cursor_message is None or cursor_message.conversation_id != conversation_id:
                    raise HTTPException(status_code=400, detail="Invalid message cursor")
                from sqlalchemy import tuple_
                query = query.where(tuple_(Message.created_at, Message.id) <
                                    tuple_(cursor_message.created_at, cursor_message.id))
            elif before:
                try:
                    cursor = datetime.fromisoformat(before)
                except ValueError:
                    raise HTTPException(status_code=400, detail="Invalid before timestamp")
                query = query.where(Message.created_at < cursor)
            rows = shard_db.scalars(query.order_by(Message.created_at.desc(), Message.id.desc()).limit(limit + 1)).all()
            has_more = len(rows) > limit
            page = rows[:limit]
            page.reverse()
            reaction_rows = shard_db.scalars(select(MessageReaction).where(
                MessageReaction.message_id.in_([row.id for row in page])
            )).all() if page else []
            reactions_by_message = {}
            for reaction in reaction_rows:
                reactions_by_message.setdefault(reaction.message_id, []).append({
                    "user_id": reaction.user_id, "emoji": reaction.emoji
                })
            serialized = []
            for row in page:
                item = serialize_message(row)
                item["reactions"] = reactions_by_message.get(row.id, [])
                serialized.append(item)
            return {
                "messages": serialized,
                "has_more": has_more,
                "next_cursor": page[0].id if has_more and page else None,
            }
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="This conversation's storage shard is temporarily unavailable")


@app.post("/users/{target_id}/block")
def block_user(target_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    if target_id == me.id or db.get(User, target_id) is None:
        raise HTTPException(status_code=404, detail="User not found")
    exists = db.scalar(select(UserBlock.id).where(UserBlock.blocker_id == me.id, UserBlock.blocked_id == target_id))
    if not exists:
        db.add(UserBlock(blocker_id=me.id, blocked_id=target_id))
        db.commit()
    return {"status": "blocked"}


@app.get("/users/blocks")
def list_blocked_users(me: User = Depends(current_user), db: Session = Depends(get_db)):
    rows = db.execute(
        select(UserBlock.blocked_id, User.username)
        .join(User, User.id == UserBlock.blocked_id)
        .where(UserBlock.blocker_id == me.id)
        .order_by(User.username_normalized)
    ).all()
    return {"blocked_users": [{"id": row.blocked_id, "username": row.username} for row in rows]}


@app.delete("/users/{target_id}/block")
def unblock_user(target_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    block = db.scalar(select(UserBlock).where(UserBlock.blocker_id == me.id, UserBlock.blocked_id == target_id))
    if block:
        db.delete(block)
        db.commit()
    return {"status": "unblocked"}


@app.post("/users/{target_id}/report", status_code=201)
def report_user(target_id: str, payload: ReportIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    if target_id == me.id or db.get(User, target_id) is None:
        raise HTTPException(status_code=404, detail="User not found")
    db.add(UserReport(reporter_id=me.id, reported_id=target_id, reason=payload.reason.strip()))
    db.commit()
    return {"status": "received"}



@app.post("/messages/{message_id}/delivered")
async def mark_delivered(message_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    shard_id = shard_id_from_message_id(message_id)
    if shard_id is None:
        raise HTTPException(status_code=404, detail="Message not found")
    try:
        with shard_session(shard_id) as shard_db:
            message = shard_db.get(Message, message_id)
            if message is None or message_is_expired(message):
                raise HTTPException(status_code=404, detail="Message not found")
            member_or_404(db, message.conversation_id, me.id)
            if message.sender_user_id == me.id:
                raise HTTPException(status_code=403, detail="Sender cannot acknowledge own message")
            changed = message.delivered_at is None
            if changed:
                message.delivered_at = datetime.now(timezone.utc)
                shard_db.commit()
                await connections.send_user(message.sender_user_id, {"type": "message.delivered", "message_id": message.id})
            return {"status": "delivered", "message_id": message.id, "changed": changed}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable")


@app.post("/messages/{message_id}/read")
async def mark_read(message_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    shard_id = shard_id_from_message_id(message_id)
    if shard_id is None:
        raise HTTPException(status_code=404, detail="Message not found")
    try:
        with shard_session(shard_id) as shard_db:
            message = shard_db.get(Message, message_id)
            if message is None or message_is_expired(message):
                raise HTTPException(status_code=404, detail="Message not found")
            member_or_404(db, message.conversation_id, me.id)
            if message.sender_user_id == me.id:
                raise HTTPException(status_code=403, detail="Sender cannot acknowledge own message")
            privacy = db.get(UserPrivacy, me.id)
            now = datetime.now(timezone.utc)
            receipts_enabled = privacy is None or privacy.read_receipts_enabled
            changed = message.read_at is None
            delivered_changed = message.delivered_at is None
            if delivered_changed:
                message.delivered_at = now
            if changed:
                # Store the recipient's private read position even when public read receipts are disabled.
                # This keeps that recipient's unread count correct without notifying the sender.
                message.read_at = now
            if changed or delivered_changed:
                shard_db.commit()
            if delivered_changed:
                await connections.send_user(message.sender_user_id, {"type": "message.delivered", "message_id": message.id})
            if changed and receipts_enabled:
                await connections.send_user(message.sender_user_id, {"type": "message.read", "message_id": message.id})
            return {"status": "read" if receipts_enabled else "read_receipts_disabled",
                    "message_id": message.id, "changed": changed}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable")


@app.patch("/messages/{message_id}")
def edit_message(message_id: str, payload: MessageEditIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    shard_id = shard_id_from_message_id(message_id)
    if shard_id is None:
        raise HTTPException(status_code=404, detail="Message not found")
    try:
        with shard_session(shard_id) as shard_db:
            message = shard_db.get(Message, message_id)
            if message is None or message.deleted_at is not None or message_is_expired(message):
                raise HTTPException(status_code=404, detail="Message not found")
            member_or_404(db, message.conversation_id, me.id)
            if message.sender_user_id != me.id:
                raise HTTPException(status_code=403, detail="Only the sender can edit this message")
            created = message.created_at
            if created.tzinfo is None:
                created = created.replace(tzinfo=timezone.utc)
            if datetime.now(timezone.utc) - created > timedelta(minutes=15):
                raise HTTPException(status_code=409, detail="Edit window has expired")
            message.body = payload.body
            message.edited_at = datetime.now(timezone.utc)
            shard_db.commit()
            shard_db.refresh(message)
            return {"message": serialize_message(message)}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable")


@app.delete("/messages/{message_id}")
def delete_message(message_id: str, me: User = Depends(current_user), db: Session = Depends(get_db)):
    shard_id = shard_id_from_message_id(message_id)
    if shard_id is None:
        raise HTTPException(status_code=404, detail="Message not found")
    try:
        with shard_session(shard_id) as shard_db:
            message = shard_db.get(Message, message_id)
            if message is None or message.deleted_at is not None or message_is_expired(message):
                raise HTTPException(status_code=404, detail="Message not found")
            member_or_404(db, message.conversation_id, me.id)
            if message.sender_user_id != me.id:
                raise HTTPException(status_code=403, detail="Only the sender can delete this message")
            message.body = "[deleted]"
            message.deleted_at = datetime.now(timezone.utc)
            shard_db.commit()
            return {"status": "deleted", "message_id": message.id}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable")


@app.post("/messages/{message_id}/reactions")
def add_reaction(message_id: str, payload: ReactionIn, me: User = Depends(current_user), db: Session = Depends(get_db)):
    shard_id = shard_id_from_message_id(message_id)
    if shard_id is None:
        raise HTTPException(status_code=404, detail="Message not found")
    try:
        with shard_session(shard_id) as shard_db:
            message = shard_db.get(Message, message_id)
            if message is None or message.deleted_at is not None:
                raise HTTPException(status_code=404, detail="Message not found")
            member_or_404(db, message.conversation_id, me.id)
            exists = shard_db.scalar(select(MessageReaction.id).where(
                MessageReaction.message_id == message_id, MessageReaction.user_id == me.id,
                MessageReaction.emoji == payload.emoji))
            if not exists:
                shard_db.add(MessageReaction(message_id=message_id, user_id=me.id, emoji=payload.emoji))
                shard_db.commit()
            return {"status": "reacted", "emoji": payload.emoji}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable")


@app.delete("/messages/{message_id}/reactions")
def remove_reaction(message_id: str, emoji: str = Query(min_length=1, max_length=16),
                    me: User = Depends(current_user), db: Session = Depends(get_db)):
    shard_id = shard_id_from_message_id(message_id)
    if shard_id is None:
        raise HTTPException(status_code=404, detail="Message not found")
    try:
        with shard_session(shard_id) as shard_db:
            message = shard_db.get(Message, message_id)
            if message is None:
                raise HTTPException(status_code=404, detail="Message not found")
            member_or_404(db, message.conversation_id, me.id)
            reaction = shard_db.scalar(select(MessageReaction).where(
                MessageReaction.message_id == message_id, MessageReaction.user_id == me.id,
                MessageReaction.emoji == emoji))
            if reaction:
                shard_db.delete(reaction)
                shard_db.commit()
            return {"status": "reaction_removed"}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=503, detail="Message storage is temporarily unavailable")


@app.websocket("/ws")
async def websocket_endpoint(websocket: WebSocket):
    """Authenticated, origin-checked event stream for mobile and browser clients."""
    origin = websocket.headers.get("origin")
    if origin and origin != "https://fixer-preview.onrender.com":
        await websocket.close(code=4403)
        return
    protocols = [item.strip() for item in websocket.headers.get("sec-websocket-protocol", "").split(",") if item.strip()]
    authorization = websocket.headers.get("authorization", "")
    scheme, _, token = authorization.partition(" ")
    if scheme.lower() != "bearer" or not token:
        token_protocol = next((item[7:] for item in protocols if item.startswith("bearer.")), "")
        token = token_protocol
    claims = decode_access_claims(token) if token else None
    if not claims:
        await websocket.close(code=4401)
        return
    user_id = claims["sub"]
    with SessionLocal() as db:
        user = db.get(User, user_id)
        device = db.scalar(select(DeviceCredential).where(
            DeviceCredential.user_id == user_id,
            DeviceCredential.fingerprint == claims["device"],
            DeviceCredential.revoked_at.is_(None)))
        if user is None or not user.is_active or device is None:
            await websocket.close(code=4401)
            return
    selected_protocol = "fixer.v1" if "fixer.v1" in protocols else None
    await connections.connect(user_id, websocket, selected_protocol)
    try:
        await websocket.send_json({"type": "connected", "protocol": "fixer.v1"})
        while True:
            incoming = await websocket.receive_text()
            if len(incoming) > 4096:
                await websocket.close(code=1009)
                return
            if incoming == "ping":
                await websocket.send_json({"type": "pong"})
                continue
            try:
                event = json.loads(incoming)
            except (TypeError, ValueError):
                await websocket.send_json({"type": "error", "code": "invalid_event"})
                continue
            if not isinstance(event, dict) or event.get("type") not in {"typing.start", "typing.stop"}:
                await websocket.send_json({"type": "error", "code": "unsupported_event"})
                continue
            conversation_id = event.get("conversation_id")
            if not isinstance(conversation_id, str) or not 1 <= len(conversation_id) <= 64:
                await websocket.send_json({"type": "error", "code": "invalid_conversation"})
                continue
            with SessionLocal() as db:
                is_member = db.scalar(select(ConversationMember.id).where(
                    ConversationMember.conversation_id == conversation_id,
                    ConversationMember.user_id == user_id,
                )) is not None
                if not is_member:
                    await websocket.send_json({"type": "error", "code": "conversation_unavailable"})
                    continue
                await connections.broadcast_typing(
                    db, conversation_id, user_id, event["type"] == "typing.start"
                )
    except WebSocketDisconnect:
        pass
    finally:
        connections.disconnect(user_id, websocket)
