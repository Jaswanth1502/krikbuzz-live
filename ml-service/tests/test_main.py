from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health():
    resp = client.get("/health")
    assert resp.status_code == 200
    assert resp.json()["status"] == "UP"


def test_models_report_untrained_status():
    resp = client.get("/models")
    assert resp.status_code == 200
    names = {m["name"] for m in resp.json()}
    assert names == {"win_probability", "player_performance", "turning_point"}
    assert all(m["trained"] is False and m["evaluated"] is False for m in resp.json())
