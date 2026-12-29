from unittest.mock import MagicMock

from config import Settings
from services.image_service import ImageService
from services.ocr_service import OcrService, is_mrz_candidate
from tests.conftest import make_synthetic_bgr_array


def test_mrz_candidate_heuristic_matches_td1_td2_td3():
    # TD3 (44 chars)
    assert is_mrz_candidate("P<UTODOE<<JOHN<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<")
    assert is_mrz_candidate("L898902C36UTO7408122F1204159ZE184226B<<<<<10")
    # TD2 (36 chars)
    assert is_mrz_candidate("I<UTOSTEVENSON<<PETER<<<<<<<<<<<<<<<")
    # TD1 (30 chars)
    assert is_mrz_candidate("I<UTOD231458907<<<<<<<<<<<<<<<")


def test_mrz_candidate_heuristic_matches_collapsed_fillers():
    # Collapsed '<' fillers (39 chars instead of 44)
    assert is_mrz_candidate("AP12345673AUT0012315F3311307<<<<<<<<<<8")
    # All '<' dropped in bottom 30% of image
    bottom_box = [[40.0, 585.0], [450.0, 585.0], [450.0, 610.0], [40.0, 610.0]]
    assert is_mrz_candidate("PPAUTSPECIMENMARIA", box=bottom_box, image_height=731)
    # Same string in upper region of image should not be flagged
    top_box = [[40.0, 100.0], [450.0, 100.0], [450.0, 125.0], [40.0, 125.0]]
    assert not is_mrz_candidate("PPAUTSPECIMENMARIA", box=top_box, image_height=731)


def test_mrz_candidate_heuristic_rejects_normal_text():
    assert not is_mrz_candidate("PASSPORT")
    assert not is_mrz_candidate("SURNAME: DOE")
    assert not is_mrz_candidate("THIS IS A REGULAR SENTENCE OF 36 CHARS")


def test_mrz_candidate_heuristic_matches_upside_down_chevrons_in_bottom_band():
    # Simulated line flipped upside down by full-page angle classifier (y=565 on 800px image)
    wide_bottom_box = [[34.0, 560.0], [1266.0, 560.0], [1266.0, 595.0], [34.0, 595.0]]
    assert is_mrz_candidate(">>>>>NH0r>>NV1SAW>d", box=wide_bottom_box, image_height=800)
    # Same string in top band should not match
    wide_top_box = [[34.0, 80.0], [1266.0, 80.0], [1266.0, 115.0], [34.0, 115.0]]
    assert not is_mrz_candidate(">>>>>NH0r>>NV1SAW>d", box=wide_top_box, image_height=800)
    # Narrow box in bottom band should not match
    narrow_bottom_box = [[34.0, 560.0], [120.0, 560.0], [120.0, 595.0], [34.0, 595.0]]
    assert not is_mrz_candidate(">>>>>NH0r>>NV1SAW>d", box=narrow_bottom_box, image_height=800)
    # Pure filler fragment split off from MRZ line 1 must not match
    assert not is_mrz_candidate("<<<<<<<<<", box=wide_bottom_box, image_height=800)


def test_parse_paddle_output_handles_none_and_scales_boxes():
    blocks, mrz = OcrService._parse_paddle_output(None)
    assert blocks == []
    assert mrz == []

    sample = [
        [
            [[[10, 20], [100, 20], [100, 50], [10, 50]], ("NAME", 0.95)],
        ]
    ]
    blocks, mrz = OcrService._parse_paddle_output(sample, scale_x=2.0, scale_y=2.0)
    assert len(blocks) == 1
    assert blocks[0].boundingBox == [[20.0, 40.0], [200.0, 40.0], [200.0, 100.0], [20.0, 100.0]]
    assert mrz == []


def test_refine_mrz_candidates_same_alnum_uses_second_keeps_raw_block():
    settings = Settings(init_model_on_startup=False, enable_mrz_crop_refine=True)
    mock_model = MagicMock()
    mock_model.predict_recognition_only.return_value = [
        [("PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<", 0.86)]
    ]
    ocr_service = OcrService(settings, ImageService(settings), mock_model)

    img = make_synthetic_bgr_array(1000, 700)
    box = [[60.0, 580.0], [980.0, 580.0], [980.0, 610.0], [60.0, 610.0]]
    blocks, mrz = OcrService._parse_paddle_output(
        [[[box, ("PPAUTSPECIMENMARIA", 0.93)]]],
        image_height=700,
    )
    assert len(mrz) == 1
    assert mrz[0].text == "PPAUTSPECIMENMARIA"

    ocr_service._refine_mrz_candidates(img, blocks, mrz, scale_x=1.0, scale_y=1.0)
    assert mrz[0].text == "PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<"
    assert mrz[0].refinedText == "PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<"
    assert mrz[0].refineMismatch is False
    # rawTextBlocks must keep the first (full-page) reading
    assert blocks[0].text == "PPAUTSPECIMENMARIA"


def test_refine_mrz_line1_different_alnum_keeps_first_and_flags_mismatch():
    # Mirrors aut_tilt_plus2.jpg: pass 1 has SPECIMEN, pass 2 corrupts to SPECTMEN and adds stray S
    settings = Settings(init_model_on_startup=False, enable_mrz_crop_refine=True)
    mock_model = MagicMock()
    mock_model.predict_recognition_only.return_value = [
        [("PPAUTSPECTMEN<<MARIA<<<<S<<<<<<<<<<<<<", 0.89)]
    ]
    ocr_service = OcrService(settings, ImageService(settings), mock_model)

    img = make_synthetic_bgr_array(1000, 700)
    box = [[60.0, 580.0], [980.0, 580.0], [980.0, 610.0], [60.0, 610.0]]
    blocks, mrz = OcrService._parse_paddle_output(
        [[[box, ("PPAUTSPECIMENMARIA<", 0.95)]]],
        image_height=700,
    )

    ocr_service._refine_mrz_candidates(img, blocks, mrz, scale_x=1.0, scale_y=1.0)
    assert mrz[0].text == "PPAUTSPECIMENMARIA<"
    assert mrz[0].refinedText == "PPAUTSPECTMEN<<MARIA<<<<S<<<<<<<<<<<<<"
    assert mrz[0].refineMismatch is True
    assert blocks[0].text == "PPAUTSPECIMENMARIA<"


def test_refine_mrz_line2_different_alnum_prefers_valid_check_digits():
    # Mirrors aut_perspective.jpg: pass 1 is clean, pass 2 inserts stray 'C' breaking opt/composite checks
    settings = Settings(init_model_on_startup=False, enable_mrz_crop_refine=True)
    mock_model = MagicMock()
    mock_model.predict_recognition_only.return_value = [
        [("AP12345673AUT0012315F3311307<<<<<<<<<<<C8", 0.95)]
    ]
    ocr_service = OcrService(settings, ImageService(settings), mock_model)

    img = make_synthetic_bgr_array(1000, 700)
    box = [[60.0, 620.0], [980.0, 620.0], [980.0, 650.0], [60.0, 650.0]]
    blocks, mrz = OcrService._parse_paddle_output(
        [[[box, ("AP12345673AUT0012315F33113078", 0.98)]]],
        image_height=700,
    )

    ocr_service._refine_mrz_candidates(img, blocks, mrz, scale_x=1.0, scale_y=1.0)
    assert mrz[0].text == "AP12345673AUT0012315F33113078"
    assert mrz[0].refinedText == "AP12345673AUT0012315F3311307<<<<<<<<<<<C8"
    assert blocks[0].text == "AP12345673AUT0012315F33113078"

    # Reverse case: pass 1 fails a check digit, pass 2 passes all check digits -> prefer pass 2
    mock_model.predict_recognition_only.return_value = [
        [("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.91)]
    ]
    blocks2, mrz2 = OcrService._parse_paddle_output(
        [[[box, ("AP12345673AUT0012315F3311307C8", 0.97)]]],
        image_height=700,
    )
    ocr_service._refine_mrz_candidates(img, blocks2, mrz2, scale_x=1.0, scale_y=1.0)
    assert mrz2[0].text == "AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8"
    assert blocks2[0].text == "AP12345673AUT0012315F3311307C8"


def test_mrz_candidate_heuristic_matches_short_line1_in_padded_upper_half():
    # Padded portrait image (593x843) where MRZ line 1 sits at y=332 (upper half) and is 22 chars
    upper_box = [[20.0, 332.0], [500.0, 332.0], [500.0, 348.0], [20.0, 348.0]]
    assert is_mrz_candidate("PMKORHONG<<GILSOON<<<<", box=upper_box, image_height=843)
    # Normal text in upper half must still be rejected
    assert not is_mrz_candidate("GROCERY LIST MILK EGGS", box=upper_box, image_height=843)


def test_rss_peak_sampler_records_peak():
    from services.ocr_service import RssPeakSampler, _get_rss_mib

    start = _get_rss_mib()
    sampler = RssPeakSampler(interval_ms=20)
    sampler.start()
    peak = sampler.stop()
    assert peak >= start * 0.9
    assert peak > 0.0


def test_line2_without_chevrons_detected_at_top_center_and_bottom():
    line2 = "M123A45670K0R8702010F3008150V20000000000000000"
    for y in (120.0, 760.0, 1420.0):
        box = [[80.0, y], [980.0, y], [980.0, y + 26.0], [80.0, y + 26.0]]
        assert is_mrz_candidate(line2, box=box, image_height=1600), f"Failed at y={y}"


def test_ordinary_uppercase_word_rejected_as_mrz_candidate():
    bottom_box = [[700.0, 1400.0], [920.0, 1400.0], [920.0, 1420.0], [700.0, 1420.0]]
    assert not is_mrz_candidate("MINISTRYOFFOREIGNAFFAIRS", box=bottom_box, image_height=1600)


def test_split_line_fragments_joined_on_same_baseline():
    raw = [
        [
            [[[100.0, 600.0], [420.0, 600.0], [420.0, 624.0], [100.0, 624.0]], ("P<AUTSPECIMEN<<MARIA", 0.95)],
            [[[425.0, 601.0], [980.0, 601.0], [980.0, 624.0], [425.0, 624.0]], ("<<<<<<<<<<<<<<<<<<<<<<<<", 0.90)],
            [[[100.0, 650.0], [980.0, 650.0], [980.0, 675.0], [100.0, 675.0]], ("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.94)],
        ]
    ]
    _, mrz = OcrService._parse_paddle_output(raw, image_height=1600)
    assert any(c.text.startswith("P<AUTSPECIMEN<<MARIA<<<<") for c in mrz), f"Got {[c.text for c in mrz]}"
    assert any(c.text.startswith("AP12345673AUT0012315F3311307") for c in mrz)


def test_tilted_line1_above_line2_at_plus4_and_minus4_degrees():
    # +4 deg tilt: line 1 right side higher than left side; line 2 directly below
    plus4_raw = [
        [
            [[[172.0, 1040.0], [1063.0, 978.0], [1063.0, 1003.0], [172.0, 1065.0]], ("PPAUTSPECIMENMARIA", 0.97)],
            [[[176.0, 1090.0], [1065.0, 1028.0], [1065.0, 1055.0], [176.0, 1117.0]], ("AP12345673AUT0012315F3311307<8", 0.97)],
        ]
    ]
    _, mrz_p4 = OcrService._parse_paddle_output(plus4_raw, image_height=1600)
    assert len(mrz_p4) == 2, f"+4 deg expected 2 candidates, got {[c.text for c in mrz_p4]}"

    # -4 deg tilt: line 1 right side lower than left side; line 2 directly below
    minus4_raw = [
        [
            [[[141.0, 978.0], [1029.0, 1040.0], [1029.0, 1065.0], [141.0, 1003.0]], ("PPAUTSPECIMENMARIA", 0.97)],
            [[[138.0, 1028.0], [1025.0, 1090.0], [1025.0, 1117.0], [138.0, 1055.0]], ("AP12345673AUT0012315F3311307<8", 0.97)],
        ]
    ]
    _, mrz_m4 = OcrService._parse_paddle_output(minus4_raw, image_height=1600)
    assert len(mrz_m4) == 2, f"-4 deg expected 2 candidates, got {[c.text for c in mrz_m4]}"


def test_fragment_join_does_not_merge_kr_dim_and_kr_sideways_at_full_resolution():
    # Exact box coordinates observed on phone-photos/kr_dim.jpeg (1200x1600)
    kr_dim_raw = [
        [
            [[[131.0, 321.0], [182.0, 308.0], [495.0, 1494.0], [444.0, 1507.0]], ("PMKORHONG<<GILSOON<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.8827)],
            [[[50.0, 333.0], [108.0, 318.0], [441.0, 1499.0], [383.0, 1515.0]], ("M123A45670K0R8702010F3008150V20000000000000000", 0.9905)],
            [[[995.0, 634.0], [1053.0, 627.0], [1124.0, 1223.0], [1066.0, 1230.0]], ("H REPUBLIC OF KOREA", 0.8912)],
            [[[691.0, 885.0], [812.0, 868.0], [871.0, 1278.0], [750.0, 1295.0]], ("IAO", 0.6424)],
            [[[967.0, 1034.0], [991.0, 1031.0], [1014.0, 1201.0], [989.0, 1204.0]], ("oNodsse/lo", 0.5678)],
        ]
    ]
    _, mrz_dim = OcrService._parse_paddle_output(kr_dim_raw, image_height=1600)
    assert len(mrz_dim) == 2, f"kr_dim expected 2 MRZ candidates, got {[c.text for c in mrz_dim]}"
    assert all(len(c.text) == 46 for c in mrz_dim), f"kr_dim merged unexpectedly: {[c.text for c in mrz_dim]}"

    # Exact box coordinates observed on phone-photos/kr_sideways.jpeg (1200x1600)
    kr_sideways_raw = [
        [
            [[[269.0, 148.0], [310.0, 148.0], [310.0, 1388.0], [269.0, 1388.0]], ("M123A45670K0R8702010F3008150V20000000000000000", 0.9859)],
            [[[339.0, 150.0], [378.0, 150.0], [378.0, 1390.0], [339.0, 1390.0]], ("PMKORHONG<<GILSOON<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.8114)],
            [[[943.0, 695.0], [972.0, 696.0], [964.0, 900.0], [935.0, 899.0]], ("/Country code", 0.9573)],
            [[[1021.0, 575.0], [1067.0, 575.0], [1067.0, 1170.0], [1021.0, 1170.0]], ("H REPUBLIC OFKOREA", 0.9078)],
            [[[714.0, 777.0], [835.0, 783.0], [813.0, 1190.0], [692.0, 1184.0]], ("IAO", 0.6944)],
            [[[658.0, 953.0], [682.0, 953.0], [682.0, 1032.0], [658.0, 1032.0]], ("OSTAR", 0.5132)],
        ]
    ]
    _, mrz_side = OcrService._parse_paddle_output(kr_sideways_raw, image_height=1600)
    assert len(mrz_side) == 2, f"kr_sideways expected 2 MRZ candidates, got {[c.text for c in mrz_side]}"
    assert all(len(c.text) == 46 for c in mrz_side), f"kr_sideways merged unexpectedly: {[c.text for c in mrz_side]}"


def test_fragment_join_never_joins_line2_with_p_line_or_overlapping_or_diff_height():
    # Even if placed adjacent on the exact same horizontal baseline, line 2 must NEVER join a P-line
    raw_l2_p = [
        [
            [[[50.0, 600.0], [500.0, 600.0], [500.0, 624.0], [50.0, 624.0]], ("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.95)],
            [[[505.0, 600.0], [950.0, 600.0], [950.0, 624.0], [505.0, 624.0]], ("P<AUTSPECIMEN<<MARIA", 0.95)],
        ]
    ]
    merged_l2_p = OcrService._merge_same_baseline_fragments(
        OcrService._parse_paddle_output(raw_l2_p, image_height=1600)[0]
    )
    assert len(merged_l2_p) == 2

    # Different heights must NOT merge
    raw_diff_h = [
        [
            [[[100.0, 600.0], [420.0, 600.0], [420.0, 624.0], [100.0, 624.0]], ("P<AUTSPECIMEN<<MARIA", 0.95)],
            [[[425.0, 580.0], [980.0, 580.0], [980.0, 650.0], [425.0, 650.0]], ("<<<<<<<<<<<<<<<<<<<<", 0.90)],
        ]
    ]
    merged_diff_h = OcrService._merge_same_baseline_fragments(
        OcrService._parse_paddle_output(raw_diff_h, image_height=1600)[0]
    )
    assert len(merged_diff_h) == 2

    # Overlapping horizontally must NOT merge
    raw_overlap = [
        [
            [[[100.0, 600.0], [500.0, 600.0], [500.0, 624.0], [100.0, 624.0]], ("P<AUTSPECIMEN<<MARIA", 0.95)],
            [[[400.0, 600.0], [900.0, 600.0], [900.0, 624.0], [400.0, 624.0]], ("<<<<<<<<<<<<<<<<<<<<", 0.90)],
        ]
    ]
    merged_overlap = OcrService._merge_same_baseline_fragments(
        OcrService._parse_paddle_output(raw_overlap, image_height=1600)[0]
    )
    assert len(merged_overlap) == 2
