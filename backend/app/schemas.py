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
