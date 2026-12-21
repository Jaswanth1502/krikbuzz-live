"""Loads versioned model artifacts from models/<name>/<version>/ (version from models/<name>/LATEST).

A model that is missing on disk is reported as not trained; nothing is ever faked.
"""

from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path

import xgboost as xgb
from pydantic import BaseModel

MODELS_DIR = Path(os.environ.get("KRIKBUZZ_MODELS_DIR", Path(__file__).resolve().parent.parent / "models"))


class ModelInfo(BaseModel):
    name: str
    version: str | None
    trained: bool
    evaluated: bool
    note: str
    test_metrics: dict | None = None
    dataset: dict | None = None
    limitations: list[str] = []


@dataclass
class LoadedModel:
    name: str
    version: str
    metadata: dict
    boosters: dict[str, xgb.Booster] = field(default_factory=dict)


def load(name: str, files: list[str], models_dir: Path = MODELS_DIR) -> LoadedModel | None:
    latest = models_dir / name / "LATEST"
    if not latest.exists():
        return None
    version = latest.read_text().strip()
    d = models_dir / name / version
    meta = json.loads((d / "metadata.json").read_text())
    boosters = {}
    for f in files:
        b = xgb.Booster()
        b.load_model(d / f)
        boosters[f.removesuffix(".json")] = b
    return LoadedModel(name, version, meta, boosters)


def describe(win: LoadedModel | None, player: LoadedModel | None) -> list[ModelInfo]:
    out = []
    for name, m in (("win_probability", win), ("player_performance", player)):
        if m is None:
            out.append(ModelInfo(name=name, version=None, trained=False, evaluated=False,
                                 note="No artifact found; run the training script"))
        else:
            out.append(ModelInfo(name=name, version=m.version, trained=True,
                                 evaluated=bool(m.metadata.get("evaluated")), note=m.metadata.get("task", ""),
                                 test_metrics=m.metadata.get("test_metrics"), dataset=m.metadata.get("dataset"),
                                 limitations=m.metadata.get("limitations", [])))
    out.append(ModelInfo(
        name="turning_point", version=win.version if win else None, trained=False, evaluated=False,
        note="Not a separately trained model: largest swings in the win_probability series. It has no accuracy "
             "metric of its own."))
    return out
