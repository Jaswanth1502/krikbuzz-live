"""Krikbuzz ML service: win probability, player performance and turning points.

Models are trained on Cricsheet data (see training/) and loaded from versioned artifacts. Every response
carries the model version; requests outside what a model was trained for are refused (422), not guessed.
"""

from __future__ import annotations

from typing import Literal

import numpy as np
import pandas as pd
import xgboost as xgb
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field, model_validator

from app import registry
from training.player_performance import (BAT_FEATURES, BOWL_FEATURES, batter_history_features,
                                         bowler_history_features)
from training.win_probability import features as win_features

app = FastAPI(title="Krikbuzz ML Service", version="0.2.0")

WIN = registry.load("win_probability", ["innings1.json", "innings2.json"])
PLAYER = registry.load("player_performance", ["batter_runs.json", "bowler_wickets.json"])


def require(model: registry.LoadedModel | None, name: str) -> registry.LoadedModel:
    if model is None:
        raise HTTPException(503, f"Model '{name}' has not been trained on this server")
    return model


class ScoreState(BaseModel):
    innings: Literal[1, 2]
    runs: int = Field(ge=0, le=600)
    wickets: int = Field(ge=0, le=10)
    legalBalls: int = Field(ge=0, le=120)
    target: int | None = Field(default=None, ge=1, le=600)
    oversPerInnings: int = 20

    @model_validator(mode="after")
    def check(self):
        if self.oversPerInnings != 20:
            raise ValueError("The win-probability model only supports 20-over innings")
        if self.innings == 2 and self.target is None:
            raise ValueError("target is required in the second innings")
        return self


class WinRequest(ScoreState):
    gender: Literal["male", "female"] = "male"


class WinResponse(BaseModel):
    battingTeamWinProbability: float
    modelVersion: str
    evaluated: bool


def _win_probs(gender: str, states: list[ScoreState]) -> np.ndarray:
    m = require(WIN, "win_probability")
    out = np.empty(len(states))
    for inn in (1, 2):
        idx = [i for i, s in enumerate(states) if s.innings == inn]
        if not idx:
            continue
        df = pd.DataFrame([{"gender": gender, "runs": states[i].runs, "wickets": states[i].wickets,
                            "legal_balls": states[i].legalBalls, "target": states[i].target} for i in idx])
        p = m.boosters[f"innings{inn}"].predict(xgb.DMatrix(win_features(df, inn)))
        # Decided states: the model was trained on live states, so return the known result.
        for j, i in enumerate(idx):
            s = states[i]
            if inn == 2 and s.runs >= s.target:
                p[j] = 1.0
            elif inn == 2 and (s.wickets >= 10 or s.legalBalls >= 120):
                p[j] = 0.0
        out[idx] = p
    return out


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "service": "krikbuzz-ml"}


@app.get("/models")
def list_models() -> list[dict]:
    return [m.model_dump() for m in registry.describe(WIN, PLAYER)]


@app.post("/v1/win-probability", response_model=WinResponse)
def win_probability(req: WinRequest) -> WinResponse:
    p = float(_win_probs(req.gender, [req])[0])
    return WinResponse(battingTeamWinProbability=round(p, 4), modelVersion=WIN.version, evaluated=True)


class TimelineState(ScoreState):
    sequence: int
    battingSide: Literal["HOME", "AWAY"]


class TurningPointRequest(BaseModel):
    gender: Literal["male", "female"] = "male"
    states: list[TimelineState] = Field(min_length=1, max_length=1000)
    top: int = Field(default=5, ge=1, le=20)
    minSwing: float = Field(default=0.08, gt=0, lt=1)


@app.post("/v1/turning-points")
def turning_points(req: TurningPointRequest) -> dict:
    """Home-team win probability after each state, and the largest swings between consecutive states."""
    p = _win_probs(req.gender, list(req.states))
    home = [float(pi if s.battingSide == "HOME" else 1 - pi) for pi, s in zip(p, req.states)]
    swings = []
    for i in range(1, len(home)):
        d = home[i] - home[i - 1]
        if abs(d) >= req.minSwing:
            swings.append({"sequence": req.states[i].sequence, "homeWinProbabilityBefore": round(home[i - 1], 4),
                           "homeWinProbabilityAfter": round(home[i], 4), "swing": round(d, 4)})
    swings.sort(key=lambda s: abs(s["swing"]), reverse=True)
    return {"modelVersion": WIN.version, "derivedFrom": "win_probability", "evaluated": False,
            "series": [{"sequence": s.sequence, "homeWinProbability": round(h, 4)} for s, h in zip(req.states, home)],
            "turningPoints": swings[: req.top]}


class BattingInnings(BaseModel):
    runs: int = Field(ge=0, le=400)
    balls: int = Field(ge=0, le=200)
    out: bool


class BatterRequest(BaseModel):
    gender: Literal["male", "female"] = "male"
    battingPosition: int = Field(ge=1, le=11)
    history: list[BattingInnings] = Field(default=[], max_length=500, description="Earlier innings, oldest first")


class BowlingSpell(BaseModel):
    balls: int = Field(ge=0, le=60)
    runs: int = Field(ge=0, le=150)
    wickets: int = Field(ge=0, le=10)


class BowlerRequest(BaseModel):
    gender: Literal["male", "female"] = "male"
    history: list[BowlingSpell] = Field(default=[], max_length=500, description="Earlier spells, oldest first")


@app.post("/v1/player-performance/batter")
def batter(req: BatterRequest) -> dict:
    m = require(PLAYER, "player_performance")
    f = batter_history_features([h.model_dump() for h in req.history], req.battingPosition, req.gender == "female")
    v = float(m.boosters["batter_runs"].predict(xgb.DMatrix(pd.DataFrame([f])[BAT_FEATURES]))[0])
    mae = m.metadata["test_metrics"]["batter_runs"]["model"]["mae"]
    return {"metric": "RUNS", "expected": round(v, 2), "testMae": mae, "modelVersion": m.version, "evaluated": True}


@app.post("/v1/player-performance/bowler")
def bowler(req: BowlerRequest) -> dict:
    m = require(PLAYER, "player_performance")
    f = bowler_history_features([h.model_dump() for h in req.history], req.gender == "female")
    v = float(m.boosters["bowler_wickets"].predict(xgb.DMatrix(pd.DataFrame([f])[BOWL_FEATURES]))[0])
    mae = m.metadata["test_metrics"]["bowler_wickets"]["model"]["mae"]
    return {"metric": "WICKETS", "expected": round(v, 2), "testMae": mae, "modelVersion": m.version, "evaluated": True}
