import logging
import re
import threading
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
TD3_LINE2_PREFIX_RE = re.compile(
    r"^[A-Z0-9<]{9}[0-9OIBSGZL][A-Z0-9<]{3}[0-9OIBSGZL]{6}[0-9OIBSGZL][MFX<][0-9OIBSGZL]{6}[0-9OIBSGZL]"
)


def _get_rss_mib() -> float:
    """Return current process resident set size (RSS) in MiB."""
    try:
        with open("/proc/self/status", "r", encoding="utf-8") as fh:
            for line in fh:
                if line.startswith("VmRSS:"):
                    parts = line.split()
                    if len(parts) >= 2:
                        return round(int(parts[1]) / 1024.0, 1)
    except OSError:
        pass
    import resource

    rss = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss
    if rss > 10 * 1024 * 1024:
        return round(rss / (1024.0 * 1024.0), 1)
    return round(rss / 1024.0, 1)


class RssPeakSampler(threading.Thread):
    """Samples process RSS every interval_ms inside the request to catch short memory spikes."""

    def __init__(self, interval_ms: int = 50) -> None:
        super().__init__(daemon=True)
        self._interval_s = max(0.01, interval_ms / 1000.0)
        self._running = True
        self.peak_mib = _get_rss_mib()

    def run(self) -> None:
        while self._running:
            cur = _get_rss_mib()
            if cur > self.peak_mib:
                self.peak_mib = cur
            time.sleep(self._interval_s)

    def stop(self) -> float:
        self._running = False
        self.join(timeout=1.0)
        cur = _get_rss_mib()
        if cur > self.peak_mib:
            self.peak_mib = cur
        return self.peak_mib


def is_td3_line2_candidate(text: str) -> bool:
    """Return True if normalized text starts with the structural TD3 MRZ line 2 pattern."""
    cleaned = "".join(text.strip().split()).upper()
    return len(cleaned) >= 28 and bool(TD3_LINE2_PREFIX_RE.match(cleaned))


def is_mrz_candidate(
    text: str,
    box: Optional[List[List[float]]] = None,
    image_height: Optional[int] = None,
) -> bool:
    """
    Simple heuristic to flag potential MRZ lines without parsing or checksum validation.

    Matches:
    1. Structural TD3 line 2 anywhere in the image (no '<', position, or exact-44 requirement).
    2. Standard 30/36/44-char lines containing '<' and >=85% [A-Z0-9<].
    3. Lines >=18 chars with at least two '<' fillers (handles CTC collapsing repeated '<').
    4. Wide lines in the bottom 35% containing >=2 chevron chars ('<' or '>') so that
       MRZ lines flipped upside down by full-page angle cls get re-run upright (cls=False).
    5. Passport line-1-like uppercase strings (starting with 'P', len >= 16, no spaces,
       100% [A-Z0-9<]) in the bottom 30% when CTC drops all trailing '<' fillers.
    """
    stripped = text.strip()
    cleaned = "".join(stripped.split()).upper()
    if not cleaned:
        return False

    if is_td3_line2_candidate(cleaned):
        return True

    valid_count = len(MRZ_VALID_CHARS_RE.findall(cleaned))
    valid_ratio = valid_count / len(cleaned)

    if len(cleaned) in MRZ_TARGET_LENGTHS and "<" in cleaned and valid_ratio >= 0.85:
        return True

    if len(cleaned) >= 18 and cleaned.count("<") >= 2 and valid_ratio >= 0.85:
        return True

    if box and image_height and image_height > 0:
        ys = [pt[1] for pt in box]
        xs = [pt[0] for pt in box]
        y_center = sum(ys) / len(ys)
        box_h = max(ys) - min(ys)
        box_w = max(xs) - min(xs)
        chevron_count = cleaned.count("<") + cleaned.count(">")
        has_alnum = any(ch.isalnum() for ch in cleaned)
        if (
            y_center >= 0.65 * image_height
            and box_h > 0
            and box_w > box_h * 5
            and len(cleaned) >= 16
            and has_alnum
            and chevron_count >= 2
        ):
            return True

        if (
            len(cleaned) >= 16
            and cleaned.startswith("P")
            and " " not in stripped
            and stripped == stripped.upper()
            and valid_ratio == 1.0
            and y_center >= 0.70 * image_height
        ):
            return True

    return False


def _scale_box(
    box: Any,
    scale_x: float,
    scale_y: float,
    offset_x: int = 0,
    offset_y: int = 0,
) -> List[List[float]]:
    return [
        [
            round(float(pt[0]) * scale_x + offset_x, 2),
            round(float(pt[1]) * scale_y + offset_y, 2),
        ]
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
        rss_start_mib = _get_rss_mib()
        sampler = RssPeakSampler(interval_ms=self._settings.rss_peak_sample_ms)
        sampler.start()
        byte_size = len(raw_bytes) if raw_bytes is not None else 0
        try:
            prepared = self._image_service.prepare(raw_bytes=raw_bytes, content_type=content_type)
            logger.info(
                "OCR request received request_id=%s dims=%dx%d bytes=%d offset=%d,%d rss_start_mib=%.1f",
                request_id or "-",
                prepared.original_width,
                prepared.original_height,
                byte_size,
                prepared.offset_x,
                prepared.offset_y,
                rss_start_mib,
            )

            raw_result = self._model_service.predict(prepared.processed_image)
            text_blocks, mrz_candidates = self._parse_paddle_output(
                raw_result,
                scale_x=prepared.scale_x,
                scale_y=prepared.scale_y,
                image_height=prepared.original_height,
                offset_x=prepared.offset_x,
                offset_y=prepared.offset_y,
            )

            if self._settings.enable_mrz_crop_refine and mrz_candidates:
                self._refine_mrz_candidates(
                    processed_image=prepared.processed_image,
                    text_blocks=text_blocks,
                    mrz_candidates=mrz_candidates,
                    scale_x=prepared.scale_x,
                    scale_y=prepared.scale_y,
                    offset_x=prepared.offset_x,
                    offset_y=prepared.offset_y,
                )
        finally:
            rss_peak_mib = sampler.stop()

        elapsed_ms = int((time.perf_counter() - start) * 1000)
        rss_end_mib = _get_rss_mib()
        logger.info(
            "OCR completed request_id=%s dims=%dx%d blocks=%d mrz_candidates=%d duration_ms=%d "
            "rss_start_mib=%.1f rss_peak_mib=%.1f rss_end_mib=%.1f",
            request_id or "-",
            prepared.original_width,
            prepared.original_height,
            len(text_blocks),
            len(mrz_candidates),
            elapsed_ms,
            rss_start_mib,
            rss_peak_mib,
            rss_end_mib,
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
    def _oriented_metrics(tb: TextBlock) -> Optional[Tuple[float, float, float, float, float, float, float, float]]:
        """Return oriented quad geometry: (cx, cy, ux, uy, proj_min, proj_max, glyph_h, text_len)."""
        if not tb.boundingBox or len(tb.boundingBox) < 4:
            return None
        pts = tb.boundingBox
        p0, p1, p2, p3 = pts[0], pts[1], pts[2], pts[3]
        wx, wy = p1[0] - p0[0], p1[1] - p0[1]
        hx, hy = p3[0] - p0[0], p3[1] - p0[1]
        w_len = (wx * wx + wy * wy) ** 0.5
        h_len = (hx * hx + hy * hy) ** 0.5
        if w_len < 1e-3 or h_len < 1e-3:
            return None
        # For rotated/vertical multi-character lines (e.g. sideways phone photos),
        # PaddleOCR's long edge is the reading baseline and the short edge is glyph height.
        if h_len > w_len and len(tb.text.strip()) >= 4:
            ux, uy = hx / h_len, hy / h_len
            glyph_h = w_len
        else:
            ux, uy = wx / w_len, wy / w_len
            glyph_h = h_len
        xs = [pt[0] for pt in pts]
        ys = [pt[1] for pt in pts]
        cx = sum(xs) / len(xs)
        cy = sum(ys) / len(ys)
        projs = [pt[0] * ux + pt[1] * uy for pt in pts]
        return (cx, cy, ux, uy, min(projs), max(projs), max(1.0, glyph_h), float(len(tb.text.strip())))

    @staticmethod
    def _cannot_join_mrz_pair(a_clean: str, b_clean: str) -> bool:
        """Never merge a line that matches TD3 line 2 structure with a line starting with 'P'."""
        a_l2 = is_td3_line2_candidate(a_clean)
        b_l2 = is_td3_line2_candidate(b_clean)
        if a_l2 and b_clean.startswith("P"):
            return True
        if b_l2 and a_clean.startswith("P"):
            return True
        if a_l2 and b_l2:
            return True
        return False

    @staticmethod
    def _merge_same_baseline_fragments(blocks: List[TextBlock]) -> List[TextBlock]:
        """Join adjacent MRZ-like fragments (e.g. split '<' filler runs) on the same oriented baseline.

        Requires:
        - Nearly parallel baseline directions (tilt-tolerant).
        - Similar glyph height (ratio >= 0.5).
        - Shared baseline (perpendicular center distance <= max(8.0, 0.5 * avg_h)).
        - No horizontal overlap along the reading axis (gap >= -0.25 * avg_h).
        - Never joins a line matching TD3 line 2 structure with a line starting with 'P'.
        """
        if len(blocks) < 2:
            return list(blocks)

        def sort_key(tb: TextBlock) -> Tuple[float, float]:
            om = OcrService._oriented_metrics(tb)
            if om is None:
                return (0.0, 0.0)
            cx, cy, ux, uy, pmin, _, _, _ = om
            perp = -cx * uy + cy * ux
            return (round(perp / 12.0), pmin)

        ordered = sorted(blocks, key=sort_key)
        merged: List[TextBlock] = []
        for cur in ordered:
            c_clean = "".join(cur.text.strip().split()).upper()
            c_mrz_chars = bool(c_clean) and len(MRZ_VALID_CHARS_RE.findall(c_clean)) / len(c_clean) >= 0.90
            c_om = OcrService._oriented_metrics(cur)

            joined = False
            if merged and c_mrz_chars and c_om is not None:
                c_cx, c_cy, c_ux, c_uy, _, _, c_h, _ = c_om
                for idx in range(len(merged) - 1, -1, -1):
                    prev = merged[idx]
                    p_clean = "".join(prev.text.strip().split()).upper()
                    p_mrz_chars = bool(p_clean) and len(MRZ_VALID_CHARS_RE.findall(p_clean)) / len(p_clean) >= 0.90
                    p_om = OcrService._oriented_metrics(prev)
                    if not (p_mrz_chars and p_om is not None):
                        continue
                    if OcrService._cannot_join_mrz_pair(p_clean, c_clean):
                        continue
                    has_lt = ("<" in p_clean) or ("<" in c_clean)
                    p_cx, p_cy, p_ux, p_uy, p_min, p_max, p_h, _ = p_om
                    avg_h = 0.5 * (p_h + c_h)
                    height_ratio = min(p_h, c_h) / max(p_h, c_h)
                    dot = abs(p_ux * c_ux + p_uy * c_uy)
                    # Perpendicular distance from cur center to prev's baseline line
                    perp_dist = abs((c_cx - p_cx) * (-p_uy) + (c_cy - p_cy) * p_ux)
                    # Reading-axis projection of cur onto prev's unit vector
                    c_projs = [pt[0] * p_ux + pt[1] * p_uy for pt in cur.boundingBox]
                    gap_after = min(c_projs) - p_max
                    gap_before = p_min - max(c_projs)
                    non_overlapping_gap = max(gap_after, gap_before)

                    if (
                        has_lt
                        and dot >= 0.96
                        and height_ratio >= 0.50
                        and perp_dist <= max(8.0, 0.50 * avg_h)
                        and non_overlapping_gap >= -0.25 * avg_h
                        and non_overlapping_gap <= max(40.0, 2.5 * avg_h)
                    ):
                        # Concatenate in reading order along prev's unit vector
                        first_tb, second_tb = (prev, cur) if gap_after >= gap_before else (cur, prev)
                        all_pts = prev.boundingBox + cur.boundingBox
                        xs = [pt[0] for pt in all_pts]
                        ys = [pt[1] for pt in all_pts]
                        union_box = [
                            [min(xs), min(ys)],
                            [max(xs), min(ys)],
                            [max(xs), max(ys)],
                            [min(xs), max(ys)],
                        ]
                        merged[idx] = TextBlock(
                            text=first_tb.text.strip() + second_tb.text.strip(),
                            confidence=round(min(prev.confidence, cur.confidence), 4),
                            boundingBox=union_box,
                        )
                        joined = True
                        break
            if not joined:
                merged.append(cur)
        return merged

    @staticmethod
    def _find_line1_above(line2: TextBlock, all_blocks: List[TextBlock]) -> Optional[TextBlock]:
        """Find a passport line-1-like block directly above, roughly parallel, overlapping line 2."""
        if not line2.boundingBox or len(line2.boundingBox) < 4:
            return None
        l2_xs = [pt[0] for pt in line2.boundingBox]
        l2_ys = [pt[1] for pt in line2.boundingBox]
        l2_min_x, l2_max_x = min(l2_xs), max(l2_xs)
        l2_yc = sum(l2_ys) / len(l2_ys)
        l2_h = max(1.0, max(l2_ys) - min(l2_ys))
        l2_dx = line2.boundingBox[1][0] - line2.boundingBox[0][0]
        l2_dy = line2.boundingBox[1][1] - line2.boundingBox[0][1]
        l2_slope = (l2_dy / l2_dx) if abs(l2_dx) > 1.0 else 0.0

        best: Optional[TextBlock] = None
        best_dist = float("inf")
        for cand in all_blocks:
            if cand is line2 or not cand.boundingBox or len(cand.boundingBox) < 4:
                continue
            cleaned = "".join(cand.text.strip().split()).upper()
            if len(cleaned) < 12 or not cleaned.startswith("P"):
                continue
            if is_td3_line2_candidate(cleaned):
                continue
            if len(MRZ_VALID_CHARS_RE.findall(cleaned)) / len(cleaned) < 0.85:
                continue
            if " " in cand.text.strip():
                continue

            c_xs = [pt[0] for pt in cand.boundingBox]
            c_ys = [pt[1] for pt in cand.boundingBox]
            c_min_x, c_max_x = min(c_xs), max(c_xs)
            c_yc = sum(c_ys) / len(c_ys)
            v_gap = l2_yc - c_yc
            if v_gap <= 0.4 * l2_h or v_gap > 5.0 * l2_h:
                continue

            overlap = min(l2_max_x, c_max_x) - max(l2_min_x, c_min_x)
            if overlap <= 0.3 * min(l2_max_x - l2_min_x, c_max_x - c_min_x):
                continue

            c_dx = cand.boundingBox[1][0] - cand.boundingBox[0][0]
            c_dy = cand.boundingBox[1][1] - cand.boundingBox[0][1]
            c_slope = (c_dy / c_dx) if abs(c_dx) > 1.0 else 0.0
            if abs(c_slope - l2_slope) > 0.20:
                continue

            if v_gap < best_dist:
                best_dist = v_gap
                best = cand
        return best

    @staticmethod
    def _parse_paddle_output(
        raw_result: Any,
        scale_x: float = 1.0,
        scale_y: float = 1.0,
        image_height: Optional[int] = None,
        offset_x: int = 0,
        offset_y: int = 0,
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
            box = _scale_box(box_raw, scale_x, scale_y, offset_x=offset_x, offset_y=offset_y)
            text_blocks.append(
                TextBlock(text=text, confidence=confidence, boundingBox=box)
            )

        merged_blocks = OcrService._merge_same_baseline_fragments(text_blocks)
        seen_keys = set()

        # Pass 1: find structural candidates (including line 2 anywhere in image)
        line2_blocks: List[TextBlock] = []
        for tb in merged_blocks:
            if is_mrz_candidate(tb.text, box=tb.boundingBox, image_height=image_height):
                key = (tb.text, tuple(tuple(p) for p in tb.boundingBox))
                if key not in seen_keys:
                    seen_keys.add(key)
                    mrz_candidates.append(
                        MrzCandidate(text=tb.text, confidence=tb.confidence, boundingBox=tb.boundingBox)
                    )
                if is_td3_line2_candidate(tb.text):
                    line2_blocks.append(tb)

        # Pass 2: for every detected TD3 line 2, find partner line 1 directly above (tilt-tolerant)
        for l2 in line2_blocks:
            partner = OcrService._find_line1_above(l2, merged_blocks)
            if partner is not None:
                key = (partner.text, tuple(tuple(p) for p in partner.boundingBox))
                if key not in seen_keys:
                    seen_keys.add(key)
                    mrz_candidates.append(
                        MrzCandidate(
                            text=partner.text,
                            confidence=partner.confidence,
                            boundingBox=partner.boundingBox,
                        )
                    )

        # Keep candidates sorted top-to-bottom for deterministic order
        mrz_candidates.sort(
            key=lambda c: sum(pt[1] for pt in c.boundingBox) / len(c.boundingBox)
            if c.boundingBox
            else 0.0
        )
        return text_blocks, mrz_candidates

    @staticmethod
    def _strip_lt(text: str) -> str:
        return "".join(text.strip().split()).upper().replace("<", "")

    @staticmethod
    def _mrz_char_val(ch: str) -> int:
        if "0" <= ch <= "9":
            return ord(ch) - ord("0")
        if "A" <= ch <= "Z":
            return ord(ch) - ord("A") + 10
        return 0

    @classmethod
    def _mrz_check_digit(cls, segment: str) -> int:
        weights = (7, 3, 1)
        return sum(cls._mrz_char_val(ch) * weights[i % 3] for i, ch in enumerate(segment)) % 10

    @classmethod
    def _td3_line2_check_score(cls, text: str) -> Tuple[int, int]:
        """Minimal check-digit score (valid_count, checked_count) used solely to choose between pass-1 and pass-2."""
        s = "".join(text.strip().split()).upper()
        if len(s) < 28:
            return (0, 0)
        if len(s) < 44 and len(s) >= 29 and "<" in s:
            pad_len = 44 - len(s)
            s = s[:-1] + ("<" * pad_len) + s[-1]
        elif len(s) < 44 and len(s) == 29:
            # All 14 optional-data '<' fillers collapsed before final composite check digit
            s = s[:28] + ("<" * 15) + s[28]

        def num_char(c: str) -> str:
            return {"O": "0", "I": "1", "B": "8", "S": "5", "G": "6", "Z": "2", "L": "1"}.get(c, c)

        def num_str(seg: str) -> str:
            return "".join(num_char(c) for c in seg)

        checks = [
            (s[0:9], num_char(s[9])),
            (num_str(s[13:19]), num_char(s[19])),
            (num_str(s[21:27]), num_char(s[27])),
        ]
        valid = 0
        checked = 0
        for seg, expected in checks:
            if expected.isdigit():
                checked += 1
                if str(cls._mrz_check_digit(seg)) == expected:
                    valid += 1
        if len(s) == 44:
            opt_raw = s[28:42]
            if all(c == "<" for c in opt_raw) and s[42] == "<":
                valid += 1
                checked += 1
            elif num_char(s[42]).isdigit():
                checked += 1
                if str(cls._mrz_check_digit(opt_raw)) == num_char(s[42]):
                    valid += 1
            comp_input = s[0:10] + s[13:20] + s[21:43]
            comp_exp = num_char(s[43])
            if comp_exp.isdigit():
                checked += 1
                if str(cls._mrz_check_digit(comp_input)) == comp_exp:
                    valid += 1
        return (valid, checked)

    def _refine_mrz_candidates(
        self,
        processed_image: np.ndarray,
        text_blocks: List[TextBlock],
        mrz_candidates: List[MrzCandidate],
        scale_x: float,
        scale_y: float,
        offset_x: int = 0,
        offset_y: int = 0,
    ) -> None:
        """Re-run recognition-only on padded, upscaled+sharpened MRZ crops.

        Never overwrites text_blocks so rawTextBlocks preserves the first (full-page) reading.
        When comparing first and second readings with '<' removed:
        - Same letters/digits: adopt second reading if it preserves more '<' (or higher conf on tie).
        - Different, line 2: prefer the reading with valid check digits.
        - Different, line 1: keep first reading and set refineMismatch=True.
        """
        img_h, img_w = processed_image.shape[:2]
        pad = self._settings.mrz_crop_padding_px
        upscale = self._settings.mrz_crop_upscale

        for candidate in mrz_candidates:
            xs = [(pt[0] - offset_x) / scale_x for pt in candidate.boundingBox]
            ys = [(pt[1] - offset_y) / scale_y for pt in candidate.boundingBox]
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
            orig_text = candidate.text
            orig_conf = candidate.confidence
            candidate.refinedText = ref_text
            candidate.refinedConfidence = ref_conf

            if self._strip_lt(orig_text) == self._strip_lt(ref_text):
                orig_lt = orig_text.count("<")
                ref_lt = ref_text.count("<")
                if ref_lt > orig_lt or (ref_lt == orig_lt and ref_conf > orig_conf):
                    candidate.text = ref_text
                    candidate.confidence = ref_conf
                candidate.refineMismatch = False
            elif is_td3_line2_candidate(orig_text) or is_td3_line2_candidate(ref_text):
                orig_valid, orig_checked = self._td3_line2_check_score(orig_text)
                ref_valid, ref_checked = self._td3_line2_check_score(ref_text)
                orig_all_ok = orig_checked > 0 and orig_valid == orig_checked
                ref_all_ok = ref_checked > 0 and ref_valid == ref_checked
                if ref_all_ok and (not orig_all_ok or ref_checked > orig_checked):
                    candidate.text = ref_text
                    candidate.confidence = ref_conf
                elif not orig_all_ok and not ref_all_ok and ref_valid > orig_valid:
                    candidate.text = ref_text
                    candidate.confidence = ref_conf
                candidate.refineMismatch = False
            else:
                # Line 1 readings disagree on letters/digits: keep pass 1 and flag
                candidate.refineMismatch = True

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
