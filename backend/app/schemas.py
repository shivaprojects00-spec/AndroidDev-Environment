from pydantic import BaseModel, Field, field_validator

class RegisterIn(BaseModel):
    username: str = Field(min_length=3, max_length=24, pattern=r"^[A-Za-z0-9_]+$")
    password: str = Field(min_length=10, max_length=128)

class LoginIn(BaseModel):
    username: str = Field(min_length=3, max_length=24)
    password: str = Field(min_length=1, max_length=128)

class RecoverIn(BaseModel):
    username: str = Field(min_length=3, max_length=24)
    recovery_key: str = Field(min_length=12, max_length=128)
    new_password: str = Field(min_length=10, max_length=128)

class ConversationCreateIn(BaseModel):
    username: str = Field(min_length=3, max_length=24)

class MessageCreateIn(BaseModel):
    client_message_id: str = Field(min_length=8, max_length=64, pattern=r"^[A-Za-z0-9_-]+$")
    body: str = Field(min_length=1, max_length=10000)

    @field_validator("body")
    @classmethod
    def body_must_not_be_whitespace(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Message cannot be empty")
        return value

class ReportIn(BaseModel):
    reason: str = Field(min_length=3, max_length=500)

    @field_validator("reason")
    @classmethod
    def report_reason_must_not_be_whitespace(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Report reason cannot be empty")
        return value


class ReactionIn(BaseModel):
    emoji: str = Field(min_length=1, max_length=16)


class MessageEditIn(BaseModel):
    body: str = Field(min_length=1, max_length=10000)

    @field_validator("body")
    @classmethod
    def edit_body_must_not_be_whitespace(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Message cannot be empty")
        return value


class DeviceChallengeIn(BaseModel):
    username: str = Field(min_length=3, max_length=24, pattern=r"^[A-Za-z0-9_]+$")
    public_key: str = Field(min_length=80, max_length=2048)


class DeviceProofIn(BaseModel):
    challenge_id: str = Field(min_length=36, max_length=36)
    signature: str = Field(min_length=40, max_length=256)


class DeviceRecoverIn(DeviceProofIn):
    recovery_key: str = Field(min_length=12, max_length=128)


class PushTokenIn(BaseModel):
    token: str = Field(min_length=20, max_length=512)


def validate_password_strength(value: str) -> str:
    if not any(ch.isalpha() for ch in value) or not any(ch.isdigit() for ch in value) or not any(not ch.isalnum() for ch in value):
        raise ValueError("Password must include letters, numbers, and at least one symbol")
    return value


class AccountRegisterIn(DeviceProofIn):
    phone_number: str = Field(min_length=8, max_length=24)
    email: str = Field(min_length=5, max_length=254)
    password: str = Field(min_length=10, max_length=128)

    @field_validator("password")
    @classmethod
    def strong_password(cls, value: str) -> str:
        return validate_password_strength(value)

    @field_validator("phone_number")
    @classmethod
    def valid_phone(cls, value: str) -> str:
        cleaned = "".join(ch for ch in value if ch.isdigit() or ch == "+")
        if len(cleaned.lstrip("+")) < 8 or cleaned.count("+") > 1 or ("+" in cleaned and not cleaned.startswith("+")):
            raise ValueError("Enter a valid phone number with country code")
        return cleaned

    @field_validator("email")
    @classmethod
    def normalize_email(cls, value: str) -> str:
        value = value.strip().lower()
        if "@" not in value or value.startswith("@") or value.endswith("@"):
            raise ValueError("Enter a valid email address")
        return value


class AccountChallengeIn(BaseModel):
    identifier: str = Field(min_length=3, max_length=254)
    public_key: str = Field(min_length=80, max_length=2048)


class PasswordLoginIn(DeviceProofIn):
    password: str = Field(min_length=1, max_length=128)


class ForgotPasswordIn(BaseModel):
    identifier: str = Field(min_length=3, max_length=254)
    recovery_key: str = Field(min_length=12, max_length=128)
    new_password: str = Field(min_length=10, max_length=128)

    @field_validator("new_password")
    @classmethod
    def strong_new_password(cls, value: str) -> str:
        return validate_password_strength(value)


class AccountUpdateIn(BaseModel):
    phone_number: str = Field(min_length=8, max_length=24)
    email: str = Field(min_length=5, max_length=254)
    password: str = Field(min_length=10, max_length=128)

    @field_validator("password")
    @classmethod
    def strong_password(cls, value: str) -> str:
        return validate_password_strength(value)

    @field_validator("phone_number")
    @classmethod
    def valid_update_phone(cls, value: str) -> str:
        cleaned = "".join(ch for ch in value if ch.isdigit() or ch == "+")
        if len(cleaned.lstrip("+")) < 8 or cleaned.count("+") > 1 or ("+" in cleaned and not cleaned.startswith("+")):
            raise ValueError("Enter a valid phone number with country code")
        return cleaned

    @field_validator("email")
    @classmethod
    def normalize_update_email(cls, value: str) -> str:
        value = value.strip().lower()
        if "@" not in value or value.startswith("@") or value.endswith("@"):
            raise ValueError("Enter a valid email address")
        return value


class PasswordChangeIn(BaseModel):
    current_password: str = Field(min_length=1, max_length=128)
    new_password: str = Field(min_length=10, max_length=128)

    @field_validator("new_password")
    @classmethod
    def strong_new_password(cls, value: str) -> str:
        return validate_password_strength(value)


class PrivacySettingsIn(BaseModel):
    profile_photo_visible: bool = True
    about_visible: bool = True
    read_receipts_enabled: bool = True


class ProfileUpdateIn(BaseModel):
    display_name: str = Field(default="", max_length=48)
    bio: str = Field(default="", max_length=160)
    photo_data: str | None = Field(default=None, max_length=84000)
    photo_mime: str | None = Field(default=None, max_length=32)

    @field_validator("photo_data")
    @classmethod
    def valid_photo_data(cls, value: str | None) -> str | None:
        if value is not None:
            import base64
            try:
                decoded = base64.b64decode(value, validate=True)
            except Exception as exc:
                raise ValueError("Profile photo data is invalid") from exc
            if not decoded or len(decoded) > 60_000:
                raise ValueError("Profile photo must be 60 KB or smaller")
        return value

    @field_validator("photo_mime")
    @classmethod
    def valid_photo_mime(cls, value: str | None) -> str | None:
        if value is not None and value not in {"image/jpeg", "image/png", "image/webp"}:
            raise ValueError("Use a JPG, PNG, or WebP profile photo")
        return value
