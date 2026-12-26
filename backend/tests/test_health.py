from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_endpoint_reports_service_identity() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    payload = response.json()
    assert payload["status"] == "ok"
    assert payload["service"] == "fixer-api"
    assert payload["retention_days"] == 20
    assert payload["storage"]["primary"] == "ok"
    assert payload["storage"]["message_shards_configured"]
