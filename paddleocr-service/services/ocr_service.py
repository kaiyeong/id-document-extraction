import logging
import re
import time
from typing import Any, List, Optional, Tuple

import cv2
import numpy as np

from config import Settings
from schemas.ocr_response import ImageInfo, MrzCandidate, OcrExtractResponse, TextBlock
from services.image_service import ImageService
from services.model_service import ModelService

logger = logging.getLogger(__name__)

MRZ_VALID_CHARS_RE = re.compile(r"[A-Z0-9<]")
MRZ_TARGET_LENGTHS = (30, 36, 44)


def is_mrz_candidate(
    text: str,
    box: Optional[List[List[float]]] = None,
    image_height: Optional[int] = None,
) -> bool:
    """
    Simple heuristic to flag potential MRZ lines without parsing or checksum validation.

    Matches:
    1. Standard 30/36/44-char lines containing '<' and >=85% [A-Z0-9<].
    2. Lines >=24 chars with at least two '<' fillers (handles CTC collapsing repeated '<').
    3. Uppercase-only, space-free alphanumeric lines >=16 chars in the bottom 30% of the image
       (handles CTC dropping all trailing '<' fillers on MRZ line 1).
    """
    stripped = text.strip()
    cleaned = "".join(stripped.split()).upper()
    if not cleaned:
        return False

    valid_count = len(MRZ_VALID_CHARS_RE.findall(cleaned))
    valid_ratio = valid_count / len(cleaned)

    if len(cleaned) in MRZ_TARGET_LENGTHS and "<" in cleaned and valid_ratio >= 0.85:
        return True

    if len(cleaned) >= 24 and cleaned.count("<") >= 2 and valid_ratio >= 0.85:
        return True

    if (
        box
        and image_height
        and image_height > 0
        and len(cleaned) >= 16
        and " " not in stripped
        and stripped == stripped.upper()
        and valid_ratio == 1.0
    ):
        y_center = sum(pt[1] for pt in box) / len(box)
        if y_center >= 0.70 * image_height:
            return True

    return False


def _scale_box(box: Any, scale_x: float, scale_y: float) -> List[List[float]]:
    return [
        [round(float(pt[0]) * scale_x, 2), round(float(pt[1]) * scale_y, 2)]
        for pt in box
    ]


class OcrService:
    """Orchestrates image preparation, PaddleOCR inference, and response formatting."""

    def __init__(
        self,
        settings: Settings,
        image_service: ImageService,
        model_service: ModelService,
    ) -> None:
        self._settings = settings
        self._image_service = image_service
        self._model_service = model_service

    def extract(
        self,
        raw_bytes: bytes,
        content_type: Optional[str],
        request_id: Optional[str] = None,
    ) -> OcrExtractResponse:
        start = time.perf_counter()
        prepared = self._image_service.prepare(raw_bytes=raw_bytes, content_type=content_type)

        raw_result = self._model_service.predict(prepared.processed_image)
        text_blocks, mrz_candidates = self._parse_paddle_output(
            raw_result,
            scale_x=prepared.scale_x,
            scale_y=prepared.scale_y,
            image_height=prepared.original_height,
        )

        if self._settings.enable_mrz_crop_refine and mrz_candidates:
            self._refine_mrz_candidates(
                processed_image=prepared.processed_image,
                text_blocks=text_blocks,
                mrz_candidates=mrz_candidates,
                scale_x=prepared.scale_x,
                scale_y=prepared.scale_y,
            )

        elapsed_ms = int((time.perf_counter() - start) * 1000)
        logger.info(
            "OCR completed request_id=%s dims=%dx%d blocks=%d mrz_candidates=%d duration_ms=%d",
            request_id or "-",
            prepared.original_width,
            prepared.original_height,
            len(text_blocks),
            len(mrz_candidates),
            elapsed_ms,
        )

        return OcrExtractResponse(
            success=True,
            engine="paddleocr",
            version=self._model_service.engine_version,
            processingTimeMs=elapsed_ms,
            image=ImageInfo(
                width=prepared.original_width,
                height=prepared.original_height,
            ),
            textBlocks=text_blocks,
            mrzCandidates=mrz_candidates,
            warnings=prepared.warnings,
            error=None,
        )

    @staticmethod
    def _parse_paddle_output(
        raw_result: Any,
        scale_x: float = 1.0,
        scale_y: float = 1.0,
        image_height: Optional[int] = None,
    ) -> Tuple[List[TextBlock], List[MrzCandidate]]:
        text_blocks: List[TextBlock] = []
        mrz_candidates: List[MrzCandidate] = []

        if not raw_result:
            return text_blocks, mrz_candidates

        # PaddleOCR returns a list of pages; single image -> raw_result[0]
        lines = raw_result[0] if isinstance(raw_result, list) and len(raw_result) > 0 else None
        if not lines:
            return text_blocks, mrz_candidates

        for line in lines:
            if not line or len(line) < 2:
                continue
            box_raw, rec = line[0], line[1]
            if not rec or len(rec) < 2:
                continue
            text = str(rec[0])
            confidence = round(float(rec[1]), 4)
            box = _scale_box(box_raw, scale_x, scale_y)

            text_blocks.append(
                TextBlock(text=text, confidence=confidence, boundingBox=box)
            )
            if is_mrz_candidate(text, box=box, image_height=image_height):
                mrz_candidates.append(
                    MrzCandidate(text=text, confidence=confidence, boundingBox=box)
                )

        return text_blocks, mrz_candidates

    def _refine_mrz_candidates(
        self,
        processed_image: np.ndarray,
        text_blocks: List[TextBlock],
        mrz_candidates: List[MrzCandidate],
        scale_x: float,
        scale_y: float,
    ) -> None:
        """Re-run recognition-only on padded, upscaled+sharpened MRZ crops to preserve '<' fillers."""
        img_h, img_w = processed_image.shape[:2]
        pad = self._settings.mrz_crop_padding_px
        upscale = self._settings.mrz_crop_upscale

        for candidate in mrz_candidates:
            xs = [pt[0] / scale_x for pt in candidate.boundingBox]
            ys = [pt[1] / scale_y for pt in candidate.boundingBox]
            x1 = max(0, int(min(xs)) - pad)
            y1 = max(0, int(min(ys)) - pad)
            x2 = min(img_w, int(max(xs)) + pad)
            y2 = min(img_h, int(max(ys)) + pad)
            if x2 <= x1 or y2 <= y1:
                continue

            crop = processed_image[y1:y2, x1:x2]
            refined_crop = self._prepare_mrz_crop(crop, upscale=upscale)
            rec_result = self._model_service.predict_recognition_only(refined_crop)
            parsed = self._parse_rec_only_output(rec_result)
            if not parsed:
                continue

            ref_text, ref_conf = parsed
            orig_lt = candidate.text.count("<")
            ref_lt = ref_text.count("<")
            if ref_lt > orig_lt or (ref_lt == orig_lt and ref_conf > candidate.confidence):
                candidate.text = ref_text
                candidate.confidence = ref_conf
                for tb in text_blocks:
                    if tb.boundingBox == candidate.boundingBox:
                        tb.text = ref_text
                        tb.confidence = ref_conf
                        break

    @staticmethod
    def _prepare_mrz_crop(crop: np.ndarray, upscale: int = 2) -> np.ndarray:
        if upscale > 1:
            crop = cv2.resize(crop, None, fx=upscale, fy=upscale, interpolation=cv2.INTER_CUBIC)
        gray = cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY)
        clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8)).apply(gray)
        blurred = cv2.GaussianBlur(clahe, (0, 0), sigmaX=1.5)
        sharpened = cv2.addWeighted(clahe, 1.5, blurred, -0.5, 0)
        return cv2.cvtColor(sharpened, cv2.COLOR_GRAY2BGR)

    @staticmethod
    def _parse_rec_only_output(raw_result: Any) -> Optional[Tuple[str, float]]:
        if not raw_result or not isinstance(raw_result, list):
            return None
        first_batch = raw_result[0]
        if not first_batch or not isinstance(first_batch, list):
            return None
        item = first_batch[0]
        if (
            isinstance(item, (list, tuple))
            and len(item) == 2
            and isinstance(item[0], str)
            and isinstance(item[1], (int, float))
        ):
            text = item[0].strip()
            if text:
                return text, round(float(item[1]), 4)
        return None
