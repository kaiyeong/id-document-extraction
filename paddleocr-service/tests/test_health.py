from fastapi.testclient import TestClient

from app import create_app
from config import Settings


def test_health_not_ready_returns_503():
    settings = Settings(init_model_on_startup=False)
    app = create_app(settings)
    with TestClient(app) as client:
        resp = client.get("/health")
        assert resp.status_code == 503
        data = resp.json()
        assert data["status"] == "unhealthy"
        assert data["ready"] is False
        assert data["modelLoaded"] is False


def test_health_ready_returns_200():
    settings = Settings(init_model_on_startup=False)
    app = create_app(settings)
    app.state.model_service._ready = True
    app.state.model_service._load_time_ms = 1234

    with TestClient(app) as client:
        resp = client.get("/health")
        assert resp.status_code == 200
        data = resp.json()
        assert data["status"] == "healthy"
        assert data["ready"] is True
        assert data["modelLoaded"] is True
        assert data["engine"] == "paddleocr"
        assert data["loadTimeMs"] == 1234
