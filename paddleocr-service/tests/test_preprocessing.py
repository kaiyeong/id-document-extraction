import numpy as np

from config import Settings
from tests.conftest import make_synthetic_bgr_array
from utils.image_preprocessor import (
    denoise_image,
    enhance_contrast,
    preprocess_image,
    resize_if_needed,
    sharpen_image,
    trim_uniform_borders,
)


def test_resize_if_needed_downscales_large_image():
    img = make_synthetic_bgr_array(width=3000, height=1500)
    resized = resize_if_needed(img, max_dimension=1500)
    assert resized.shape[1] == 1500
    assert resized.shape[0] == 750


def test_resize_if_needed_keeps_small_image():
    img = make_synthetic_bgr_array(width=800, height=600)
    resized = resize_if_needed(img, max_dimension=2500)
    assert resized.shape == img.shape


def test_enhance_contrast_preserves_shape_and_dtype():
    img = make_synthetic_bgr_array(400, 300)
    out = enhance_contrast(img, clip_limit=1.5, tile_grid_size=8)
    assert out.shape == img.shape
    assert out.dtype == np.uint8


def test_denoise_and_sharpen_preserve_shape():
    img = make_synthetic_bgr_array(400, 300)
    denoised = denoise_image(img, strength=3)
    sharpened = sharpen_image(denoised, amount=0.3)
    assert denoised.shape == img.shape
    assert sharpened.shape == img.shape


def test_preprocess_pipeline_runs_with_all_options():
    settings = Settings(
        enable_contrast_enhancement=True,
        enable_denoise=True,
        enable_sharpen=True,
        max_inference_dimension=1000,
    )
    img = make_synthetic_bgr_array(2000, 1000)
    out = preprocess_image(img, settings)
    assert out.shape == (500, 1000, 3)


def test_trim_uniform_borders_removes_white_padding_and_tracks_offset():
    canvas = np.full((843, 593, 3), 255, dtype=np.uint8)
    rng = np.random.default_rng(42)
    content = rng.integers(0, 200, size=(413, 593, 3), dtype=np.uint8)
    # Place textured content at y=0..413 with solid white padding at y=413..843
    canvas[:413, :, :] = content
    trimmed, off_x, off_y = trim_uniform_borders(canvas, padding_px=8)
    assert off_x == 0
    assert off_y == 0
    assert trimmed.shape[1] == 593
    assert 413 <= trimmed.shape[0] <= 430


def test_trim_uniform_borders_keeps_unpadded_image_unchanged():
    rng = np.random.default_rng(7)
    img = rng.integers(0, 255, size=(400, 600, 3), dtype=np.uint8)
    trimmed, off_x, off_y = trim_uniform_borders(img, padding_px=8)
    assert trimmed.shape == img.shape
    assert off_x == 0
    assert off_y == 0
