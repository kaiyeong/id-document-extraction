from dataclasses import dataclass
from typing import List, Optional, Tuple

import numpy as np

from config import Settings
from utils.image_preprocessor import preprocess_image
from utils.image_validator import validate_and_decode_image


@dataclass
class PreparedImage:
    processed_image: np.ndarray
    original_width: int
    original_height: int
    scale_x: float
    scale_y: float
    warnings: List[str]


class ImageService:
    """Validates, decodes, and preprocesses uploaded document images in memory."""

    def __init__(self, settings: Settings) -> None:
        self._settings = settings

    def prepare(self, raw_bytes: bytes, content_type: Optional[str]) -> PreparedImage:
        bgr_img, orig_w, orig_h, warnings = validate_and_decode_image(
            raw_bytes=raw_bytes,
            content_type=content_type,
            settings=self._settings,
        )
        processed = preprocess_image(bgr_img, self._settings)
        proc_h, proc_w = processed.shape[:2]

        scale_x = orig_w / float(proc_w) if proc_w > 0 else 1.0
        scale_y = orig_h / float(proc_h) if proc_h > 0 else 1.0

        return PreparedImage(
            processed_image=processed,
            original_width=orig_w,
            original_height=orig_h,
            scale_x=scale_x,
            scale_y=scale_y,
            warnings=warnings,
        )
