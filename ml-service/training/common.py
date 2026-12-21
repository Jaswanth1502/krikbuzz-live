"""Shared helpers: time-based splits, metrics and versioned artifact writing."""

from __future__ import annotations

import hashlib
import json
import platform
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
import pandas as pd
import sklearn
import xgboost
from sklearn.metrics import brier_score_loss, log_loss, roc_auc_score

MODELS = Path(__file__).resolve().parent.parent / "models"
TRAIN_END = pd.Timestamp("2024-01-01")   # train: matches before 2024
VALID_END = pd.Timestamp("2025-01-01")   # validation: 2024; test: 2025 onwards


def split(df: pd.DataFrame) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame]:
    return df[df.date < TRAIN_END], df[(df.date >= TRAIN_END) & (df.date < VALID_END)], df[df.date >= VALID_END]


def classification_metrics(y: np.ndarray, p: np.ndarray) -> dict:
    p = np.clip(p, 1e-6, 1 - 1e-6)
    return {"log_loss": round(float(log_loss(y, p)), 4), "brier": round(float(brier_score_loss(y, p)), 4),
            "roc_auc": round(float(roc_auc_score(y, p)), 4),
            "accuracy": round(float(((p >= 0.5) == y).mean()), 4), "rows": int(len(y))}


def calibration_table(y: np.ndarray, p: np.ndarray, bins: int = 10) -> list[dict]:
    edges = np.linspace(0, 1, bins + 1)
    out = []
    for lo, hi in zip(edges[:-1], edges[1:]):
        mask = (p >= lo) & (p < hi if hi < 1 else p <= hi)
        if mask.sum():
            out.append({"bin": f"{lo:.1f}-{hi:.1f}", "rows": int(mask.sum()),
                        "mean_predicted": round(float(p[mask].mean()), 4),
                        "observed_rate": round(float(y[mask].mean()), 4)})
    return out


def regression_metrics(y: np.ndarray, p: np.ndarray) -> dict:
    err = p - y
    return {"mae": round(float(np.abs(err).mean()), 4), "rmse": round(float(np.sqrt((err ** 2).mean())), 4),
            "rows": int(len(y))}


def dataset_fingerprint(data_dir: Path) -> dict:
    sha = (data_dir / "SHA256").read_text().strip() if (data_dir / "SHA256").exists() else None
    names = sorted(p.name for p in data_dir.glob("*.json"))
    return {"source": "Cricsheet (https://cricsheet.org), ODC-BY 1.0", "archive": data_dir.name,
            "archive_sha256": sha, "files": len(names),
            "file_list_sha256": hashlib.sha256("\n".join(names).encode()).hexdigest()}


def new_version() -> str:
    return datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")


def write_artifact(name: str, version: str, files: dict[str, object], metadata: dict) -> Path:
    """files: filename -> xgboost Booster/sklearn-free object with save_model, or dict (written as JSON)."""
    target = MODELS / name / version
    target.mkdir(parents=True, exist_ok=True)
    for fname, obj in files.items():
        if isinstance(obj, dict):
            (target / fname).write_text(json.dumps(obj, indent=2))
        else:
            obj.save_model(target / fname)
    metadata = {"name": name, "version": version, "created_at": datetime.now(timezone.utc).isoformat(),
                "libraries": {"xgboost": xgboost.__version__, "scikit-learn": sklearn.__version__,
                              "python": platform.python_version()}, **metadata}
    (target / "metadata.json").write_text(json.dumps(metadata, indent=2))
    (MODELS / name / "LATEST").write_text(version + "\n")
    return target
