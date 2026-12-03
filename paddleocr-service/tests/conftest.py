import io
from typing import List

import numpy as np
import pytest
from PIL import Image, ImageDraw, ImageFont


@pytest.fixture(autouse=True)
def _clear_token_env(monkeypatch):
    """Isolate unit tests from container-level API token environment variables."""
    monkeypatch.delenv("PADDLEOCR_API_TOKEN", raising=False)
    monkeypatch.delenv("API_TOKEN", raising=False)


def make_synthetic_document_bytes(
    width: int = 800,
    height: int = 500,
    lines: List[str] | None = None,
    fmt: str = "PNG",
) -> bytes:
    """Create a synthetic high-contrast document image with text for testing."""
    img = Image.new("RGB", (width, height), color=(245, 245, 245))
    draw = ImageDraw.Draw(img)

    # Draw subtle border and grid texture so Laplacian sharpness is high
    draw.rectangle([20, 20, width - 20, height - 20], outline=(30, 30, 30), width=3)

    text_lines = lines or [
        "PASSPORT",
        "SURNAME: DOE",
        "GIVEN NAMES: JOHN",
        "P<UTODOE<<JOHN<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<",
        "L898902C36UTO7408122F1204159ZE184226B<<<<<10",
    ]
    font = ImageFont.load_default()
    y = 50
    for line in text_lines:
        draw.text((40, y), line, fill=(10, 10, 10), font=font)
        y += 45

    buf = io.BytesIO()
    img.save(buf, format=fmt)
    return buf.getvalue()


def make_synthetic_bgr_array(width: int = 600, height: int = 400) -> np.ndarray:
    """Create a synthetic BGR numpy array with sharp edges."""
    arr = np.full((height, width, 3), 240, dtype=np.uint8)
    arr[50:150, 50:250] = (20, 20, 20)
    arr[200:260, 100:500] = (40, 40, 40)
    return arr
