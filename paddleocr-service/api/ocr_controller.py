import hmac
import logging
import time
from typing import Optional

from fastapi import APIRouter, Depends, File, Header, Request, UploadFile
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse

from config import Settings
from schemas.ocr_response import ErrorDetail, HealthResponse, OcrExtractResponse
from services.model_service import ModelNotReadyError, ModelService
from services.ocr_service import OcrService
from utils.image_validator import ImageValidationError

logger = logging.getLogger(__name__)

router = APIRouter()


def get_settings(request: Request) -> Settings:
    return request.app.state.settings


def get_model_service(request: Request) -> ModelService:
    return request.app.state.model_service


def get_ocr_service(request: Request) -> OcrService:
    return request.app.state.ocr_service


def _verify_token(
    settings: Settings,
    x_api_token: Optional[str],
) -> bool:
    configured = settings.api_token.strip() if settings.api_token else ""
    if not configured:
        return True
    if not x_api_token:
        return False
    return hmac.compare_digest(
        x_api_token.strip().encode("utf-8"),
        configured.encode("utf-8"),
    )


@router.get("/health", response_model=HealthResponse)
async def health_check(
    model_service: ModelService = Depends(get_model_service),
) -> JSONResponse:
    ready = model_service.is_ready
    body = HealthResponse(
        status="healthy" if ready else "unhealthy",
        ready=ready,
        engine="paddleocr",
        version=model_service.engine_version,
        modelLoaded=ready,
        loadTimeMs=model_service.load_time_ms,
        error=model_service.load_error,
    )
    return JSONResponse(
        status_code=200 if ready else 503,
        content=body.model_dump(),
    )


@router.post("/api/v1/ocr/extract", response_model=OcrExtractResponse)
async def extract_ocr(
    file: UploadFile = File(...),
    x_request_id: Optional[str] = Header(default=None, alias="X-Request-Id"),
    x_api_token: Optional[str] = Header(default=None, alias="X-API-Token"),
    settings: Settings = Depends(get_settings),
    model_service: ModelService = Depends(get_model_service),
    ocr_service: OcrService = Depends(get_ocr_service),
) -> JSONResponse:
    start = time.perf_counter()

    if not _verify_token(settings, x_api_token):
        resp = OcrExtractResponse(
            success=False,
            engine="paddleocr",
            version=model_service.engine_version,
            processingTimeMs=0,
            error=ErrorDetail(code="UNAUTHORIZED", message="Invalid or missing API token."),
        )
        return JSONResponse(status_code=401, content=resp.model_dump())

    raw_bytes: Optional[bytes] = None
    try:
        raw_bytes = await file.read(settings.max_upload_size_bytes + 1)
        if len(raw_bytes) > settings.max_upload_size_bytes:
            raise ImageValidationError(
                "IMAGE_TOO_LARGE",
                f"Image exceeds maximum allowed size of {settings.max_upload_size_bytes} bytes.",
                413,
            )

        result = await run_in_threadpool(
            ocr_service.extract,
            raw_bytes,
            file.content_type,
            x_request_id,
        )
        return JSONResponse(status_code=200, content=result.model_dump())

    except ImageValidationError as exc:
        elapsed_ms = int((time.perf_counter() - start) * 1000)
        logger.warning(
            "OCR validation failed request_id=%s code=%s duration_ms=%d",
            x_request_id or "-",
            exc.code,
            elapsed_ms,
        )
        resp = OcrExtractResponse(
            success=False,
            engine="paddleocr",
            version=model_service.engine_version,
            processingTimeMs=elapsed_ms,
            error=ErrorDetail(code=exc.code, message=exc.message),
        )
        return JSONResponse(status_code=exc.status_code, content=resp.model_dump())

    except ModelNotReadyError as exc:
        elapsed_ms = int((time.perf_counter() - start) * 1000)
        logger.warning(
            "OCR rejected because model is not ready request_id=%s duration_ms=%d",
            x_request_id or "-",
            elapsed_ms,
        )
        resp = OcrExtractResponse(
            success=False,
            engine="paddleocr",
            version=model_service.engine_version,
            processingTimeMs=elapsed_ms,
            error=ErrorDetail(code="OCR_FAILED", message=str(exc)),
        )
        return JSONResponse(status_code=503, content=resp.model_dump())

    except Exception as exc:
        elapsed_ms = int((time.perf_counter() - start) * 1000)
        logger.error(
            "OCR internal failure request_id=%s error_type=%s duration_ms=%d",
            x_request_id or "-",
            type(exc).__name__,
            elapsed_ms,
        )
        resp = OcrExtractResponse(
            success=False,
            engine="paddleocr",
            version=model_service.engine_version,
            processingTimeMs=elapsed_ms,
            error=ErrorDetail(
                code="OCR_FAILED",
                message="OCR processing failed due to an internal error.",
            ),
        )
        return JSONResponse(status_code=500, content=resp.model_dump())

    finally:
        raw_bytes = None
        await file.close()
