import cv2
import numpy as np

from config import Settings


def resize_if_needed(image: np.ndarray, max_dimension: int) -> np.ndarray:
    """Downscale image proportionally if either dimension exceeds max_dimension."""
    height, width = image.shape[:2]
    largest = max(height, width)
    if largest <= max_dimension:
        return image

    scale = max_dimension / float(largest)
    new_width = max(1, int(round(width * scale)))
    new_height = max(1, int(round(height * scale)))
    return cv2.resize(image, (new_width, new_height), interpolation=cv2.INTER_AREA)


def enhance_contrast(
    image: np.ndarray,
    clip_limit: float = 1.5,
    tile_grid_size: int = 8,
) -> np.ndarray:
    """Apply gentle CLAHE contrast enhancement on the L channel in LAB color space."""
    lab = cv2.cvtColor(image, cv2.COLOR_BGR2LAB)
    l_channel, a_channel, b_channel = cv2.split(lab)
    clahe = cv2.createCLAHE(
        clipLimit=clip_limit,
        tileGridSize=(tile_grid_size, tile_grid_size),
    )
    l_enhanced = clahe.apply(l_channel)
    merged = cv2.merge((l_enhanced, a_channel, b_channel))
    return cv2.cvtColor(merged, cv2.COLOR_LAB2BGR)


def denoise_image(image: np.ndarray, strength: int = 3) -> np.ndarray:
    """Apply gentle non-local means denoising."""
    return cv2.fastNlMeansDenoisingColored(
        image,
        None,
        h=strength,
        hColor=strength,
        templateWindowSize=7,
        searchWindowSize=21,
    )


def sharpen_image(image: np.ndarray, amount: float = 0.3) -> np.ndarray:
    """Apply gentle unsharp masking."""
    blurred = cv2.GaussianBlur(image, (0, 0), sigmaX=1.5)
    return cv2.addWeighted(image, 1.0 + amount, blurred, -amount, 0)


def preprocess_image(image: np.ndarray, settings: Settings) -> np.ndarray:
    """Run configured gentle preprocessing pipeline on a BGR image."""
    processed = resize_if_needed(image, settings.max_inference_dimension)

    if settings.enable_denoise:
        processed = denoise_image(processed, strength=settings.denoise_strength)

    if settings.enable_contrast_enhancement:
        processed = enhance_contrast(
            processed,
            clip_limit=settings.clahe_clip_limit,
            tile_grid_size=settings.clahe_tile_grid_size,
        )

    if settings.enable_sharpen:
        processed = sharpen_image(processed, amount=settings.sharpen_amount)

    return processed
