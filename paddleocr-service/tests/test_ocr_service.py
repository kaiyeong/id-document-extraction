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


def test_refine_mrz_candidates_updates_both_mrz_and_text_block():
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
    assert blocks[0].text == "PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<"
