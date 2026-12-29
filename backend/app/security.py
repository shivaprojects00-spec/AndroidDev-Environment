import os
import secrets
from datetime import datetime, timedelta, timezone

import jwt
from pwdlib import PasswordHash

password_hash = PasswordHash.recommended()
JWT_SECRET = os.getenv("FIXER_JWT_SECRET", "DEV-ONLY-change-this-secret-before-deployment")
JWT_ALGORITHM = "HS256"
ACCESS_TOKEN_MINUTES = int(os.getenv("FIXER_ACCESS_TOKEN_MINUTES", "60"))


def hash_secret(value: str) -> str:
    return password_hash.hash(value)


def verify_secret(value: str, encoded: str) -> bool:
    try:
        return password_hash.verify(value, encoded)
    except Exception:
        return False


def create_access_token(user_id: str, device_fingerprint: str) -> str:
    now = datetime.now(timezone.utc)
    payload = {
        "sub": user_id,
        "device": device_fingerprint,
        "iat": now,
        "exp": now + timedelta(minutes=ACCESS_TOKEN_MINUTES),
        "jti": secrets.token_urlsafe(12),
    }
    return jwt.encode(payload, JWT_SECRET, algorithm=JWT_ALGORITHM)


def decode_access_token(token: str) -> str | None:
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=[JWT_ALGORITHM])
        subject = payload.get("sub")
        return subject if isinstance(subject, str) else None
    except jwt.PyJWTError:
        return None


def new_recovery_key() -> str:
    # Displayed once at account creation; only its Argon2 hash is stored.
    return "FIXER-" + secrets.token_urlsafe(24)


def verify_device_signature(public_key_b64: str, message: str, signature_b64: str) -> bool:
    """Verify a SHA-256 ECDSA signature from an Android Keystore P-256 key."""
    import base64
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec

    try:
        public_bytes = base64.b64decode(public_key_b64, validate=True)
        signature = base64.b64decode(signature_b64, validate=True)
        public_key = serialization.load_der_public_key(public_bytes)
        if not isinstance(public_key, ec.EllipticCurvePublicKey):
            return False
        if not isinstance(public_key.curve, ec.SECP256R1):
            return False
        public_key.verify(signature, message.encode("utf-8"), ec.ECDSA(hashes.SHA256()))
        return True
    except Exception:
        return False


def device_fingerprint(public_key_b64: str) -> str:
    import base64
    import hashlib
    return hashlib.sha256(base64.b64decode(public_key_b64, validate=True)).hexdigest()


def validate_device_public_key(public_key_b64: str) -> bool:
    import base64
    from cryptography.hazmat.primitives import serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    try:
        key = serialization.load_der_public_key(base64.b64decode(public_key_b64, validate=True))
        return isinstance(key, ec.EllipticCurvePublicKey) and isinstance(key.curve, ec.SECP256R1)
    except Exception:
        return False


def decode_access_claims(token: str) -> dict | None:
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=[JWT_ALGORITHM])
        if not isinstance(payload.get("sub"), str) or not isinstance(payload.get("device"), str):
            return None
        return payload
    except jwt.PyJWTError:
        return None
