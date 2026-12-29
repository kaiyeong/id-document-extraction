import logging
import os
import threading
import time
from pathlib import Path
from typing import Any, Optional

import numpy as np

from config import Settings

logger = logging.getLogger(__name__)


class ModelNotReadyError(Exception):
    """Raised when OCR inference is requested before the model is initialized."""


class ModelService:
    """Manages lifecycle and thread-safe inference for the singleton PaddleOCR model."""

    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._ocr: Optional[Any] = None
        self._lock = threading.Lock()
        self._ready = False
        self._load_error: Optional[str] = None
        self._load_time_ms: Optional[int] = None
        self._engine_version: str = "2.8.1"

    @property
    def is_ready(self) -> bool:
        return self._ready

    @property
    def load_error(self) -> Optional[str]:
        return self._load_error

    @property
    def load_time_ms(self) -> Optional[int]:
        return self._load_time_ms

    @property
    def engine_version(self) -> str:
        return self._engine_version

    def _configure_model_cache_dir(self) -> Path:
        paddle_home = Path(self._settings.paddle_home)
        paddle_home.mkdir(parents=True, exist_ok=True)
        os.environ["PADDLE_HOME"] = str(paddle_home)
        return paddle_home

    def _verify_offline_models(self, paddle_home: Path) -> None:
        if not self._settings.offline_mode:
            return
        model_files = list(paddle_home.rglob("*.pdmodel"))
        if not model_files:
            raise RuntimeError(
                f"Offline mode is enabled but no .pdmodel files were found in {paddle_home}. "
                "Pre-seed the model volume before starting in offline mode."
            )

    def initialize(self) -> None:
        """Initialize PaddleOCR once at application startup."""
        start = time.perf_counter()
        try:
            paddle_home = self._configure_model_cache_dir()
            self._verify_offline_models(paddle_home)

            import paddleocr  # noqa: WPS433
            from paddleocr import PaddleOCR  # noqa: WPS433

            self._engine_version = getattr(paddleocr, "__version__", "2.8.1")

            # Point PaddleOCR's internal cache directory to the persistent volume
            if hasattr(paddleocr, "paddleocr") and hasattr(paddleocr.paddleocr, "BASE_DIR"):
                paddleocr.paddleocr.BASE_DIR = str(paddle_home) + "/"

            logger.info(
                "Initializing PaddleOCR model (lang=%s, use_angle_cls=%s, use_gpu=%s, cache=%s)",
                self._settings.ocr_lang,
                self._settings.use_angle_cls,
                self._settings.use_gpu,
                paddle_home,
            )

            self._ocr = PaddleOCR(
                use_angle_cls=self._settings.use_angle_cls,
                lang=self._settings.ocr_lang,
                use_gpu=self._settings.use_gpu,
                rec_batch_num=self._settings.rec_batch_num,
                show_log=False,
            )
            self._load_time_ms = int((time.perf_counter() - start) * 1000)
            self._ready = True
            self._load_error = None
            logger.info("PaddleOCR model ready in %d ms", self._load_time_ms)
        except Exception as exc:
            self._ready = False
            self._load_error = str(exc)
            logger.error("Failed to initialize PaddleOCR model: %s", exc)
            raise

    def predict(self, image: np.ndarray) -> Any:
        """Run thread-safe OCR inference on a BGR numpy image."""
        if not self._ready or self._ocr is None:
            raise ModelNotReadyError("OCR model is not initialized yet.")

        with self._lock:
            return self._ocr.ocr(image, cls=self._settings.use_angle_cls)

    def predict_recognition_only(self, crop: np.ndarray) -> Any:
        """Run thread-safe recognition-only inference on a cropped text line."""
        if not self._ready or self._ocr is None:
            raise ModelNotReadyError("OCR model is not initialized yet.")

        with self._lock:
            return self._ocr.ocr(crop, det=False, rec=True, cls=False)
