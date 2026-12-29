from typing import List, Optional
from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Configuration for the PaddleOCR image recognition service."""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # Service
    app_name: str = "paddleocr-service"
    app_version: str = "1.0.0"
    host: str = "0.0.0.0"
    port: int = 8000
    log_level: str = "INFO"

    # Security (service-to-service token; empty disables token check in local dev)
    api_token: Optional[str] = Field(
        default=None,
        validation_alias=AliasChoices("PADDLEOCR_API_TOKEN", "API_TOKEN", "api_token"),
    )

    # PaddleOCR model settings
    ocr_lang: str = "en"
    use_angle_cls: bool = True
    use_gpu: bool = False
    rec_batch_num: int = 1
    paddle_home: str = "/app/models"
    offline_mode: bool = False
    init_model_on_startup: bool = True

    # Upload & validation limits
    max_upload_size_bytes: int = 10 * 1024 * 1024  # 10 MB
    min_image_width: int = 200
    min_image_height: int = 200
    max_image_width: int = 10000
    max_image_height: int = 10000
    allowed_mime_types: List[str] = [
        "image/jpeg",
        "image/png",
        "image/webp",
        "image/tiff",
        "image/bmp",
    ]

    # Preprocessing parameters
    enable_orientation_correction: bool = True
    enable_contrast_enhancement: bool = True
    clahe_clip_limit: float = 1.5
    clahe_tile_grid_size: int = 8
    enable_denoise: bool = False
    denoise_strength: int = 3
    enable_sharpen: bool = False
    sharpen_amount: float = 0.3
    max_inference_dimension: int = 1600
    enable_margin_trim: bool = True
    rss_peak_sample_ms: int = 50

    # MRZ candidate second-pass crop recognition (image recognition only, no parsing)
    enable_mrz_crop_refine: bool = True
    mrz_crop_padding_px: int = 8
    mrz_crop_upscale: int = 2

    # Quality thresholds (Laplacian variance)
    blur_reject_threshold: float = 10.0
    blur_warn_threshold: float = 50.0


settings = Settings()
