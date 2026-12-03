import pytest
from fastapi.testclient import TestClient

from app import create_app
from config import Settings
from tests.conftest import make_synthetic_document_bytes


@pytest.mark.real_model
def test_real_paddleocr_model_extracts_synthetic_document(tmp_path):
    settings = Settings(
        init_model_on_startup=False,
        paddle_home=str(tmp_path / "models"),
    )
    app = create_app(settings)
    app.state.model_service.initialize()

    img_bytes = make_synthetic_document_bytes(
        width=900,
        height=500,
        lines=[
            "PASSPORT",
            "SURNAME DOE",
            "P<UTODOE<<JOHN<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<",
        ],
    )

    with TestClient(app) as client:
        health = client.get("/health")
        assert health.status_code == 200
        assert health.json()["ready"] is True

        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("synthetic.png", img_bytes, "image/png")},
        )
        assert resp.status_code == 200
        body = resp.json()
        assert body["success"] is True
        assert body["engine"] == "paddleocr"
        assert body["image"] == {"width": 900, "height": 500}
        assert isinstance(body["textBlocks"], list)
        assert len(body["textBlocks"]) > 0
