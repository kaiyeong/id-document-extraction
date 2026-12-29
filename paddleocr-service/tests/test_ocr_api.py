from unittest.mock import MagicMock

from fastapi.testclient import TestClient

from app import create_app
from config import Settings
from tests.conftest import make_synthetic_document_bytes


def _make_ready_app(mock_ocr_output=None, **setting_overrides):
    settings = Settings(init_model_on_startup=False, **setting_overrides)
    app = create_app(settings)
    mock_ocr = MagicMock()
    mock_ocr.ocr.return_value = mock_ocr_output
    app.state.model_service._ocr = mock_ocr
    app.state.model_service._ready = True
    app.state.model_service._engine_version = "2.8.1"
    return app


def test_valid_upload_returns_structured_schema():
    mock_output = [
        [
            [[[10, 10], [200, 10], [200, 40], [10, 40]], ("PASSPORT", 0.9912)],
            [
                [[10, 200], [700, 200], [700, 230], [10, 230]],
                ("P<UTODOE<<JOHN<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.9645),
            ],
        ]
    ]
    app = _make_ready_app(mock_output)
    img_bytes = make_synthetic_document_bytes(800, 500)

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("passport.png", img_bytes, "image/png")},
            headers={"X-Request-Id": "req-123"},
        )

    assert resp.status_code == 200
    body = resp.json()
    assert body["success"] is True
    assert body["engine"] == "paddleocr"
    assert body["version"] == "2.8.1"
    assert isinstance(body["processingTimeMs"], int)
    assert body["image"] == {"width": 800, "height": 500}
    assert len(body["textBlocks"]) == 2
    assert body["textBlocks"][0]["text"] == "PASSPORT"
    assert body["textBlocks"][0]["confidence"] == 0.9912
    assert len(body["mrzCandidates"]) == 1
    assert body["mrzCandidates"][0]["text"].startswith("P<UTODOE")
    assert body["error"] is None


def test_empty_ocr_output_returns_empty_arrays():
    app = _make_ready_app([None])
    img_bytes = make_synthetic_document_bytes(800, 500)

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("blank.png", img_bytes, "image/png")},
        )

    assert resp.status_code == 200
    body = resp.json()
    assert body["success"] is True
    assert body["textBlocks"] == []
    assert body["mrzCandidates"] == []


def test_invalid_image_bytes_returns_400():
    app = _make_ready_app([])
    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("bad.png", b"not-an-image", "image/png")},
        )

    assert resp.status_code == 400
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "INVALID_IMAGE"


def test_unsupported_mime_type_returns_400():
    app = _make_ready_app([])
    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.pdf", b"%PDF-1.4", "application/pdf")},
        )

    assert resp.status_code == 400
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "INVALID_IMAGE"


def test_oversize_upload_returns_413():
    app = _make_ready_app([], max_upload_size_bytes=1024)
    img_bytes = make_synthetic_document_bytes(800, 500)
    assert len(img_bytes) > 1024

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("big.png", img_bytes, "image/png")},
        )

    assert resp.status_code == 413
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "IMAGE_TOO_LARGE"


def test_too_small_dimensions_returns_422():
    app = _make_ready_app([])
    tiny_bytes = make_synthetic_document_bytes(100, 100)

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("tiny.png", tiny_bytes, "image/png")},
        )

    assert resp.status_code == 422
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "IMAGE_QUALITY_TOO_LOW"


def test_blank_image_returns_document_not_recognized_not_too_blurry():
    import io
    from PIL import Image

    buf = io.BytesIO()
    Image.new("RGB", (800, 500), color=(255, 255, 255)).save(buf, format="PNG")
    app = _make_ready_app([])

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("blank.png", buf.getvalue(), "image/png")},
        )

    assert resp.status_code == 422
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "DOCUMENT_NOT_RECOGNIZED"
    assert "blurry" not in body["error"]["message"].lower()


def test_ocr_exception_returns_500_without_stack_trace():
    app = _make_ready_app()
    app.state.model_service._ocr.ocr.side_effect = RuntimeError("internal paddle crash")
    img_bytes = make_synthetic_document_bytes(800, 500)

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.png", img_bytes, "image/png")},
        )

    assert resp.status_code == 500
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "OCR_FAILED"
    assert "Traceback" not in body["error"]["message"]
    assert "internal paddle crash" not in body["error"]["message"]


def test_model_not_ready_returns_503():
    settings = Settings(init_model_on_startup=False)
    app = create_app(settings)
    img_bytes = make_synthetic_document_bytes(800, 500)

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.png", img_bytes, "image/png")},
        )

    assert resp.status_code == 503
    body = resp.json()
    assert body["success"] is False
    assert body["error"]["code"] == "OCR_FAILED"


def test_api_token_enforced_when_configured():
    app = _make_ready_app([None], api_token="secret-token")
    img_bytes = make_synthetic_document_bytes(800, 500)

    with TestClient(app) as client:
        # Health stays open without token
        health = client.get("/health")
        assert health.status_code == 200

        # No token -> 401 UNAUTHORIZED
        unauth = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.png", img_bytes, "image/png")},
        )
        assert unauth.status_code == 401
        assert unauth.json()["error"]["code"] == "UNAUTHORIZED"
        assert "secret-token" not in unauth.text

        # Wrong token -> 401 UNAUTHORIZED
        wrong = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.png", img_bytes, "image/png")},
            headers={"X-API-Token": "wrong-token"},
        )
        assert wrong.status_code == 401
        assert wrong.json()["error"]["code"] == "UNAUTHORIZED"

        # Correct token -> 200
        auth = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.png", img_bytes, "image/png")},
            headers={"X-API-Token": "secret-token"},
        )
        assert auth.status_code == 200


def test_empty_api_token_disables_auth(monkeypatch):
    monkeypatch.setenv("PADDLEOCR_API_TOKEN", "")
    app = _make_ready_app([None], api_token="")
    img_bytes = make_synthetic_document_bytes(800, 500)

    with TestClient(app) as client:
        resp = client.post(
            "/api/v1/ocr/extract",
            files={"file": ("doc.png", img_bytes, "image/png")},
        )
        assert resp.status_code == 200


def test_paddleocr_api_token_env_var_loaded(monkeypatch):
    monkeypatch.setenv("PADDLEOCR_API_TOKEN", "env-token-789")
    s = Settings(init_model_on_startup=False)
    assert s.api_token == "env-token-789"
