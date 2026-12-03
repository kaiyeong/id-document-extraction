import numpy as np

from config import Settings
from tests.conftest import make_synthetic_bgr_array
from utils.image_preprocessor import (
    denoise_image,
    enhance_contrast,
    preprocess_image,
    resize_if_needed,
    sharpen_image,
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
