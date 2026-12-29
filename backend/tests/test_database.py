from sqlalchemy import create_engine
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.database import Base
from app.models import Conversation, ConversationMember, User
from app.shard_models import Message, ShardBase


def test_unique_normalized_username():
    engine = create_engine("sqlite:///:memory:")
    Base.metadata.create_all(engine)
    with Session(engine) as session:
        session.add(User(username="Shiva", username_normalized="shiva", password_hash="x", recovery_key_hash="y"))
        session.commit()
        session.add(User(username="SHIVA", username_normalized="shiva", password_hash="x", recovery_key_hash="y"))
        try:
            session.commit()
            assert False, "duplicate normalized username should fail"
        except IntegrityError:
            session.rollback()


def test_duplicate_client_message_id_rejected_by_database():
    engine = create_engine("sqlite:///:memory:")
    Base.metadata.create_all(engine)
    ShardBase.metadata.create_all(engine)
    with Session(engine) as session:
        user = User(username="Aarav", username_normalized="aarav", password_hash="x", recovery_key_hash="y")
        conversation = Conversation()
        session.add_all([user, conversation])
        session.flush()
        session.add(ConversationMember(conversation_id=conversation.id, user_id=user.id))
        session.add(Message(id="s0_00000000-0000-0000-0000-000000000001", conversation_id=conversation.id, sender_user_id=user.id,
            client_message_id="client-msg-001", body="Hello"))
        session.commit()
        session.add(Message(id="s0_00000000-0000-0000-0000-000000000002", conversation_id=conversation.id, sender_user_id=user.id,
            client_message_id="client-msg-001", body="Retry"))
        try:
            session.commit()
            assert False, "duplicate message ID should fail"
        except IntegrityError:
            session.rollback()
