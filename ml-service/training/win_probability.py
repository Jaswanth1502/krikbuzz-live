"""Train the T20 win-probability model on Cricsheet ball-by-ball data.

Two gradient-boosted classifiers (first innings, chase) predict P(batting team wins) from the score state
after a delivery. Monotonic constraints encode cricket sense (more runs / fewer wickets lost never lowers the
batting side's chance). Evaluation is on a later, held-out time period and compared with baselines.

Usage: python -m training.win_probability --data datasets/raw/t20s_json
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import pandas as pd
import xgboost as xgb
from sklearn.linear_model import LogisticRegression

from training.common import (calibration_table, classification_metrics, dataset_fingerprint, new_version, split,
                             write_artifact, TRAIN_END, VALID_END)
from training.cricsheet import build_tables

BALLS = 120
FEATURES = {
    1: ["female", "runs", "wickets", "balls_left"],
    2: ["female", "runs_needed", "wickets", "balls_left", "required_rate", "target"],
}
# +1 increasing, -1 decreasing, 0 unconstrained, aligned with FEATURES
MONOTONE = {1: (0, 1, -1, 1), 2: (0, -1, -1, 1, -1, 0)}


def features(df: pd.DataFrame, innings: int) -> pd.DataFrame:
    """Same transformation used at serving time (see app/models.py)."""
    out = pd.DataFrame(index=df.index)
    out["female"] = (df["gender"] == "female").astype(int)
    out["wickets"] = df["wickets"]
    out["balls_left"] = BALLS - df["legal_balls"].clip(upper=BALLS)
    if innings == 1:
        out["runs"] = df["runs"]

    else:
        out["target"] = df["target"]
        out["runs_needed"] = (df["target"] - df["runs"]).clip(lower=0)
        out["required_rate"] = out["runs_needed"] * 6 / out["balls_left"].clip(lower=1)
    return out[FEATURES[innings]]


def match_weights(df: pd.DataFrame) -> np.ndarray:
    # Every match counts equally, however many deliveries it had.
    return (1.0 / df.groupby("match_id")["match_id"].transform("size")).to_numpy()


def train(data_dir: Path) -> Path:
    balls, _, _, excluded = build_tables(data_dir)
    balls = balls[balls.legal_balls > 0]
    tr, va, te = split(balls)
    boosters, metrics, params_used = {}, {}, {}
    for inn in (1, 2):
        parts = [d[d.innings == inn] for d in (tr, va, te)]
        X = [features(p, inn) for p in parts]
        y = [p["batting_team_won"].to_numpy() for p in parts]
        w = [match_weights(p) for p in parts]
        params = {"objective": "binary:logistic", "eval_metric": "logloss", "max_depth": 4, "eta": 0.05,
                  "subsample": 0.8, "colsample_bytree": 1.0, "min_child_weight": 1e-3, "lambda": 1.0,
                  "monotone_constraints": "(" + ",".join(map(str, MONOTONE[inn])) + ")", "seed": 7}
        dtr = xgb.DMatrix(X[0], label=y[0], weight=w[0])
        dva = xgb.DMatrix(X[1], label=y[1], weight=w[1])
        booster = xgb.train(params, dtr, num_boost_round=2000, evals=[(dva, "valid")],
                            early_stopping_rounds=50, verbose_eval=False)
        best = booster.best_iteration + 1
        booster = booster[:best]
        p_test = booster.predict(xgb.DMatrix(X[2]))

        prior = float(np.average(y[0], weights=w[0]))
        logreg = LogisticRegression(max_iter=1000).fit(X[0].fillna(0), y[0], sample_weight=w[0])
        p_lr = logreg.predict_proba(X[2].fillna(0))[:, 1]

        metrics[f"innings_{inn}"] = {
            "model": classification_metrics(y[2], p_test),
            "baseline_constant_prior": classification_metrics(y[2], np.full(len(y[2]), prior)),
            "baseline_logistic_regression": classification_metrics(y[2], p_lr),
            "calibration": calibration_table(y[2], p_test),
            "by_stage": {
                label: classification_metrics(y[2][m], p_test[m])
                for label, m in (("overs_1_6", X[2]["balls_left"].to_numpy() > 84),
                                 ("overs_7_15", (X[2]["balls_left"].to_numpy() <= 84) & (X[2]["balls_left"].to_numpy() > 30)),
                                 ("overs_16_20", X[2]["balls_left"].to_numpy() <= 30))
                if m.sum() and len(set(y[2][m])) > 1
            },
            "train_prior_batting_side_wins": round(prior, 4),
        }
        boosters[f"innings{inn}.json"] = booster
        params_used[f"innings_{inn}"] = {**params, "num_boost_round": best}

    count = lambda d: int(d.match_id.nunique())  # noqa: E731
    meta = {
        "task": "P(batting team wins) after each delivery of a 20-over match, regular innings only",
        "evaluated": True,
        "dataset": {**dataset_fingerprint(data_dir), "eligible_matches": count(balls), "excluded_matches": excluded,
                    "split": {"train": f"before {TRAIN_END.date()}", "validation": f"{TRAIN_END.date()} to {VALID_END.date()}",
                              "test": f"from {VALID_END.date()}"},
                    "matches": {"train": count(tr), "validation": count(va), "test": count(te)},
                    "date_range": [str(balls.date.min().date()), str(balls.date.max().date())]},
        "features": FEATURES, "monotone_constraints": {str(k): v for k, v in MONOTONE.items()},
        "params": params_used,
        "metrics_note": "Test metrics are per delivery, weighted equally per row; matches from the test period were "
                        "never used for training or early stopping.",
        "test_metrics": metrics,
        "limitations": [
            "No team-strength, venue, pitch or player features: two very different sides in the same score state "
            "get the same probability.",
            "Trained on international T20s only (men and women); not valid for other formats or reduced-overs games.",
            "Ties, no-results and D/L or awarded results are excluded from training.",
        ],
    }
    return write_artifact("win_probability", new_version(), boosters, meta)


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--data", type=Path, default=Path("datasets/raw/t20s_json"))
    print(train(p.parse_args().data))
