"""Krikbuzz ML service.

Stage 1 exposes only health and model-registry endpoints. Prediction endpoints are added in
Stage 12, and every model reports whether it has actually been trained and evaluated.
"""

from fastapi import FastAPI

from app.registry import MODEL_REGISTRY

app = FastAPI(title="Krikbuzz ML Service", version="0.1.0")


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "service": "krikbuzz-ml"}


@app.get("/models")
def list_models() -> list[dict]:
    return [m.model_dump() for m in MODEL_REGISTRY]
