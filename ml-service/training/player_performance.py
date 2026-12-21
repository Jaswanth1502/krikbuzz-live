"""Train player-performance models: expected runs for a batter's next innings and expected wickets for a
bowler's next spell in a T20, from that player's earlier innings only (no look-ahead).

Usage: python -m training.player_performance --data datasets/raw/t20s_json
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import pandas as pd
import xgboost as xgb

from training.common import (dataset_fingerprint, new_version, regression_metrics, split, write_artifact,
                             TRAIN_END, VALID_END)
from training.cricsheet import build_tables

WINDOW = 10
BAT_FEATURES = ["female", "position", "prior_innings", "recent_mean_runs", "recent_strike_rate",
                "recent_out_rate", "career_mean_runs"]
BOWL_FEATURES = ["female", "prior_spells", "recent_wickets_per_spell", "recent_economy",
                 "recent_balls_per_spell", "career_wickets_per_spell"]


def batter_history_features(history: list[dict], position: int, female: bool) -> dict:
    """history: earlier innings, oldest first, each {runs, balls, out}. Same code path for training and serving."""
    recent = history[-WINDOW:]
    runs = np.array([h["runs"] for h in recent], dtype=float)
    balls = np.array([h["balls"] for h in recent], dtype=float)
    outs = np.array([1.0 if h["out"] else 0.0 for h in recent])
    return {
        "female": int(female), "position": position, "prior_innings": len(history),
        "recent_mean_runs": runs.mean() if len(recent) else np.nan,
        "recent_strike_rate": runs.sum() * 100 / balls.sum() if balls.sum() else np.nan,
        "recent_out_rate": outs.mean() if len(recent) else np.nan,
        "career_mean_runs": float(np.mean([h["runs"] for h in history])) if history else np.nan,
    }


def bowler_history_features(history: list[dict], female: bool) -> dict:
    """history: earlier spells, oldest first, each {balls, runs, wickets}."""
    recent = history[-WINDOW:]
    w = np.array([h["wickets"] for h in recent], dtype=float)
    b = np.array([h["balls"] for h in recent], dtype=float)
    r = np.array([h["runs"] for h in recent], dtype=float)
    return {
        "female": int(female), "prior_spells": len(history),
        "recent_wickets_per_spell": w.mean() if len(recent) else np.nan,
        "recent_economy": r.sum() * 6 / b.sum() if b.sum() else np.nan,
        "recent_balls_per_spell": b.mean() if len(recent) else np.nan,
        "career_wickets_per_spell": float(np.mean([h["wickets"] for h in history])) if history else np.nan,
    }


def _rolling(df: pd.DataFrame, make) -> pd.DataFrame:
    rows = []
    for _, g in df.sort_values(["date", "match_id"]).groupby("player", sort=False):
        hist: list[dict] = []
        for rec in g.to_dict("records"):
            rows.append({**make(hist, rec), "date": rec["date"], "match_id": rec["match_id"], "target": rec["_target"]})
            hist.append(rec)
    return pd.DataFrame(rows)


def _fit(name: str, feats: list[str], data: pd.DataFrame, baseline_col: str) -> tuple[xgb.Booster, dict, dict]:
    tr, va, te = split(data)
    params = {"objective": "count:poisson", "eval_metric": "rmse", "max_depth": 4, "eta": 0.05, "subsample": 0.8,
              "seed": 7}
    dtr = xgb.DMatrix(tr[feats], label=tr["target"])
    dva = xgb.DMatrix(va[feats], label=va["target"])
    b = xgb.train(params, dtr, 2000, evals=[(dva, "valid")], early_stopping_rounds=50, verbose_eval=False)
    best = b.best_iteration + 1
    b = b[:best]
    pred = b.predict(xgb.DMatrix(te[feats]))
    y = te["target"].to_numpy()
    global_mean = float(tr["target"].mean())
    base = te[baseline_col].fillna(global_mean).to_numpy()
    has_history = te[baseline_col].notna().to_numpy()
    metrics = {
        "model": regression_metrics(y, pred),
        "baseline_global_mean": regression_metrics(y, np.full(len(y), global_mean)),
        "baseline_player_career_mean": regression_metrics(y, base),
        "model_players_with_history": regression_metrics(y[has_history], pred[has_history]),
        "baseline_career_mean_players_with_history": regression_metrics(y[has_history], base[has_history]),
    }
    counts = {"train_rows": len(tr), "validation_rows": len(va), "test_rows": len(te)}
    return b, metrics, {**params, "num_boost_round": best, **counts}


def train(data_dir: Path) -> Path:
    _, batting, bowling, _ = build_tables(data_dir)
    batting = batting.assign(_target=batting["runs"])
    bowling = bowling[bowling["balls"] > 0].assign(_target=bowling["wickets"])
    bat = _rolling(batting, lambda h, r: batter_history_features(h, r["position"], r["gender"] == "female"))
    bowl = _rolling(bowling, lambda h, r: bowler_history_features(h, r["gender"] == "female"))

    bat_model, bat_metrics, bat_info = _fit("batter_runs", BAT_FEATURES, bat, "career_mean_runs")
    bowl_model, bowl_metrics, bowl_info = _fit("bowler_wickets", BOWL_FEATURES, bowl, "career_wickets_per_spell")
    meta = {
        "task": "Expected runs (batter) and wickets (bowler) in a player's next T20 innings, from earlier innings only",
        "evaluated": True,
        "dataset": {**dataset_fingerprint(data_dir),
                    "split": {"train": f"before {TRAIN_END.date()}", "validation": f"{TRAIN_END.date()} to {VALID_END.date()}",
                              "test": f"from {VALID_END.date()}"}},
        "features": {"batter_runs": BAT_FEATURES, "bowler_wickets": BOWL_FEATURES}, "window": WINDOW,
        "params": {"batter_runs": bat_info, "bowler_wickets": bowl_info},
        "test_metrics": {"batter_runs": bat_metrics, "bowler_wickets": bowl_metrics},
        "limitations": [
            "Uses only the player's own past T20I numbers: no opposition, venue, conditions or match situation.",
            "Batting position is an input; for a batter who has not batted yet the caller must supply the expected one.",
            "Runs and wickets in a single T20 innings are very noisy; expect large errors for any individual game.",
        ],
    }
    return write_artifact("player_performance", new_version(),
                          {"batter_runs.json": bat_model, "bowler_wickets.json": bowl_model}, meta)


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--data", type=Path, default=Path("datasets/raw/t20s_json"))
    print(train(p.parse_args().data))
