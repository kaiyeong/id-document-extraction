import logging
import threading
from contextlib import asynccontextmanager
from typing import AsyncIterator

from fastapi import FastAPI

from api.ocr_controller import router as ocr_router
from config import Settings, settings as default_settings
from services.image_service import ImageService
from services.model_service import ModelService
from services.ocr_service import OcrService


def configure_logging(level: str) -> None:
    logging.basicConfig(
        level=getattr(logging, level.upper(), logging.INFO),
        format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
    )


def create_app(app_settings: Settings = default_settings) -> FastAPI:
    configure_logging(app_settings.log_level)

    model_service = ModelService(app_settings)
    image_service = ImageService(app_settings)
    ocr_service = OcrService(
        settings=app_settings,
        image_service=image_service,
        model_service=model_service,
    )

    @asynccontextmanager
    async def lifespan(application: FastAPI) -> AsyncIterator[None]:
        if not app_settings.api_token or not app_settings.api_token.strip():
            logging.getLogger(__name__).warning(
                "PADDLEOCR_API_TOKEN is empty; API token authentication is DISABLED (local dev only)."
            )
        if app_settings.init_model_on_startup:
            init_thread = threading.Thread(
                target=model_service.initialize,
                name="paddleocr-model-init",
                daemon=True,
            )
            init_thread.start()
        yield

    application = FastAPI(
        title=app_settings.app_name,
        version=app_settings.app_version,
        lifespan=lifespan,
    )
    application.state.settings = app_settings
    application.state.model_service = model_service
    application.state.image_service = image_service
    application.state.ocr_service = ocr_service
    application.include_router(ocr_router)
    return application


app = create_app()
