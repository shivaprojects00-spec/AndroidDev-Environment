"""Optional Firebase Cloud Messaging delivery for backgrounded devices."""
import json
import logging
import os
import urllib.error
import urllib.request

logger = logging.getLogger(__name__)
FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"


def send_fcm_notification(token: str, sender: str, body: str, conversation_id: str) -> bool:
    """Send one FCM HTTP v1 message. Missing credentials safely disables push."""
    raw_credentials = os.getenv("FIXER_FIREBASE_SERVICE_ACCOUNT_JSON", "").strip()
    if not raw_credentials:
        return False
    try:
        from google.auth.transport.requests import Request
        from google.oauth2 import service_account

        info = json.loads(raw_credentials)
        project_id = os.getenv("FIXER_FIREBASE_PROJECT_ID") or info.get("project_id")
        if not project_id:
            logger.error("FCM is configured without a Firebase project ID")
            return False
        credentials = service_account.Credentials.from_service_account_info(
            info, scopes=[FCM_SCOPE]
        )
        credentials.refresh(Request())
        payload = {
            "message": {
                "token": token,
                "notification": {
                    "title": sender,
                    "body": body[:160],
                },
                "data": {
                    "type": "message.new",
                    "conversation_id": conversation_id,
                    "sender": sender,
                },
                "android": {"priority": "HIGH"},
            }
        }
        request = urllib.request.Request(
            f"https://fcm.googleapis.com/v1/projects/{project_id}/messages:send",
            data=json.dumps(payload).encode("utf-8"),
            headers={
                "Authorization": f"Bearer {credentials.token}",
                "Content-Type": "application/json; charset=utf-8",
            },
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=10) as response:
            return 200 <= response.status < 300
    except urllib.error.HTTPError as exc:
        # Invalid/expired registration tokens should be removed, not retried forever.
        logger.warning("FCM rejected a device notification (HTTP %s)", exc.code)
        return False
    except Exception:
        logger.exception("FCM notification delivery failed")
        return False
