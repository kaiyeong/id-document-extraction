import io
from typing import List, Optional, Tuple

import cv2
import numpy as np
from PIL import Image, ImageOps, UnidentifiedImageError

from config import Settings

ALLOWED_PIL_FORMATS = {"JPEG", "PNG", "WEBP", "TIFF", "BMP"}


class ImageValidationError(Exception):
    """Raised when an uploaded image fails validation or quality checks."""

    def __init__(self, code: str, message: str, status_code: int = 400) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code


def validate_and_decode_image(
    raw_bytes: bytes,
    content_type: Optional[str],
    settings: Settings,
) -> Tuple[np.ndarray, int, int, List[str]]:
    """
    Validate file size, MIME type, actual image content, dimensions, and blur.

    Returns:
        Tuple of (bgr_image, width, height, warnings).
    """
    if not raw_bytes:
        raise ImageValidationError("INVALID_IMAGE", "Uploaded file is empty.", 400)

    if len(raw_bytes) > settings.max_upload_size_bytes:
        raise ImageValidationError(
            "IMAGE_TOO_LARGE",
            f"Image exceeds maximum allowed size of {settings.max_upload_size_bytes} bytes.",
            413,
        )

    if content_type:
        normalized_ct = content_type.split(";")[0].strip().lower()
        if (
            normalized_ct != "application/octet-stream"
            and normalized_ct not in settings.allowed_mime_types
        ):
            raise ImageValidationError(
                "INVALID_IMAGE",
                f"Unsupported content type '{normalized_ct}'.",
                400,
            )

    # Verify actual image bytes with Pillow
    try:
        with Image.open(io.BytesIO(raw_bytes)) as img_check:
            img_format = (img_check.format or "").upper()
            if img_format not in ALLOWED_PIL_FORMATS:
                raise ImageValidationError(
                    "INVALID_IMAGE",
                    f"Unsupported or unrecognized image format '{img_format or 'unknown'}'.",
                    400,
                )
            img_check.verify()
    except ImageValidationError:
        raise
    except (UnidentifiedImageError, OSError, ValueError) as exc:
        raise ImageValidationError(
            "INVALID_IMAGE",
            f"Invalid or corrupted image file: {exc}",
            400,
        ) from exc

    # Re-open to decode pixels and apply EXIF orientation if configured
    try:
        with Image.open(io.BytesIO(raw_bytes)) as img:
            if settings.enable_orientation_correction:
                img = ImageOps.exif_transpose(img)
            rgb_img = img.convert("RGB")
            np_rgb = np.array(rgb_img)
    except (UnidentifiedImageError, OSError, ValueError) as exc:
        raise ImageValidationError(
            "INVALID_IMAGE",
            f"Failed to decode image pixels: {exc}",
            400,
        ) from exc

    bgr_img = cv2.cvtColor(np_rgb, cv2.COLOR_RGB2BGR)
    height, width = bgr_img.shape[:2]

    if width < settings.min_image_width or height < settings.min_image_height:
        raise ImageValidationError(
            "IMAGE_QUALITY_TOO_LOW",
            (
                f"Image dimensions ({width}x{height}) are below minimum required "
                f"({settings.min_image_width}x{settings.min_image_height})."
            ),
            422,
        )

    if width > settings.max_image_width or height > settings.max_image_height:
        raise ImageValidationError(
            "IMAGE_TOO_LARGE",
            (
                f"Image dimensions ({width}x{height}) exceed maximum allowed "
                f"({settings.max_image_width}x{settings.max_image_height})."
            ),
            413,
        )

    warnings: List[str] = []
    gray = cv2.cvtColor(bgr_img, cv2.COLOR_BGR2GRAY)
    dynamic_range = int(gray.max()) - int(gray.min())
    pixel_std = float(gray.std())
    if dynamic_range < 10 or pixel_std < 3.0:
        raise ImageValidationError(
            "DOCUMENT_NOT_RECOGNIZED",
            "Image appears blank or has no readable content.",
            422,
        )

    laplacian_var = float(cv2.Laplacian(gray, cv2.CV_64F).var())
    if laplacian_var < settings.blur_reject_threshold:
        raise ImageValidationError(
            "IMAGE_QUALITY_TOO_LOW",
            f"Image is too blurry for reliable OCR (sharpness score {laplacian_var:.2f}).",
            422,
        )
    if laplacian_var < settings.blur_warn_threshold:
        warnings.append(
            f"Low image sharpness detected (score {laplacian_var:.2f}); OCR accuracy may be reduced."
        )

    return bgr_img, width, height, warnings
