from typing import List, Optional
from pydantic import BaseModel, Field


class ImageInfo(BaseModel):
    width: int
    height: int


class TextBlock(BaseModel):
    text: str
    confidence: float
    boundingBox: List[List[float]]


class MrzCandidate(BaseModel):
    text: str
    confidence: float
    boundingBox: List[List[float]]
    refinedText: Optional[str] = None
    refinedConfidence: Optional[float] = None
    refineMismatch: bool = False


class ErrorDetail(BaseModel):
    code: str
    message: str


class OcrExtractResponse(BaseModel):
    success: bool
    engine: str = "paddleocr"
    version: str
    processingTimeMs: int
    image: Optional[ImageInfo] = None
    textBlocks: List[TextBlock] = Field(default_factory=list)
    mrzCandidates: List[MrzCandidate] = Field(default_factory=list)
    warnings: List[str] = Field(default_factory=list)
    error: Optional[ErrorDetail] = None


class HealthResponse(BaseModel):
    status: str
    ready: bool
    engine: str = "paddleocr"
    version: str
    modelLoaded: bool
    loadTimeMs: Optional[int] = None
    error: Optional[str] = None
