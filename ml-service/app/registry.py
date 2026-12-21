from pydantic import BaseModel


class ModelInfo(BaseModel):
    name: str
    version: str | None
    trained: bool
    evaluated: bool
    note: str


# Honest status: nothing has been trained yet. Updated in Stage 12 from models/*/metadata.json.
MODEL_REGISTRY: list[ModelInfo] = [
    ModelInfo(name=n, version=None, trained=False, evaluated=False, note="Not implemented until Stage 12")
    for n in ("win_probability", "player_performance", "turning_point")
]
