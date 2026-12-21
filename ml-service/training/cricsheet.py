"""Parse Cricsheet JSON (format 1.x, https://cricsheet.org/format/json/) into tidy tables.

Only fields documented by Cricsheet are used: info.{dates, gender, match_type, overs, balls_per_over, teams,
outcome, registry.people}, innings[].{team, overs[].deliveries[], target, super_over, penalty_runs} and
delivery.{batter, bowler, non_striker, runs.{batter, extras, total}, extras.{wides, noballs, ...}, wickets[]}.
"""

from __future__ import annotations

import json
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

import pandas as pd

# Dismissals credited to the bowler (Laws of Cricket); run outs etc. are not.
BOWLER_WICKETS = {"bowled", "caught", "caught and bowled", "lbw", "stumped", "hit wicket"}


@dataclass
class ParsedMatch:
    match_id: str
    usable_for_win_model: bool
    reason: str
    balls: list[dict]
    batting: list[dict]
    bowling: list[dict]


def _is_legal(delivery: dict) -> bool:
    extras = delivery.get("extras", {})
    return "wides" not in extras and "noballs" not in extras


def parse_match(match_id: str, data: dict) -> ParsedMatch:
    info = data["info"]
    date = info["dates"][0]
    gender = info.get("gender", "male")
    outcome = info.get("outcome", {})
    winner = outcome.get("winner")
    people = info.get("registry", {}).get("people", {})
    regular = [inn for inn in data.get("innings", []) if not inn.get("super_over")]

    reason = ""
    if info.get("balls_per_over", 6) != 6:
        reason = "balls_per_over != 6"
    elif info.get("overs") != 20:
        reason = "not a 20-over match"
    elif winner is None:
        reason = "no winner (tie / no result)"
    elif "method" in outcome:
        reason = f"decided by {outcome['method']}"
    elif "eliminator" in outcome or "bowl_out" in outcome:
        reason = "tie decided by super over / bowl-out"
    elif len(regular) != 2:
        reason = "not exactly two innings"
    else:
        tgt = regular[1].get("target", {})
        if tgt.get("overs", 20) != 20:
            reason = "reduced-overs chase"

    balls, batting, bowling = [], [], []
    for idx, inn in enumerate(regular[:2]):
        team = inn["team"]
        target = inn.get("target", {}).get("runs") if idx == 1 else None
        runs = inn.get("penalty_runs", {}).get("pre", 0)
        wickets = 0
        legal = 0
        bat: dict[str, dict] = {}
        bowl: dict[str, dict] = {}
        order: list[str] = []
        for over in inn.get("overs", []):
            for d in over.get("deliveries", []):
                r = d["runs"]
                runs += r["total"]
                is_legal = _is_legal(d)
                if is_legal:
                    legal += 1
                striker = d["batter"]
                for name in (striker, d["non_striker"]):
                    if name not in bat:
                        bat[name] = {"runs": 0, "balls": 0, "out": False, "position": len(order) + 1}
                        order.append(name)
                if "wides" not in d.get("extras", {}):
                    bat[striker]["balls"] += 1
                bat[striker]["runs"] += r["batter"]
                b = bowl.setdefault(d["bowler"], {"balls": 0, "runs": 0, "wickets": 0})
                if is_legal:
                    b["balls"] += 1
                ex = d.get("extras", {})
                b["runs"] += r["batter"] + ex.get("wides", 0) + ex.get("noballs", 0)
                for w in d.get("wickets", []):
                    if w.get("kind") in ("retired hurt", "retired not out"):
                        continue
                    wickets += 1
                    if w["player_out"] in bat:
                        bat[w["player_out"]]["out"] = True
                    if w.get("kind") in BOWLER_WICKETS:
                        b["wickets"] += 1
                balls.append({
                    "match_id": match_id, "date": date, "gender": gender, "innings": idx + 1,
                    "batting_team": team, "runs": runs, "wickets": min(wickets, 10), "legal_balls": legal,
                    "target": target, "batting_team_won": int(winner == team) if winner else None,
                })
        for name, s in bat.items():
            batting.append({"match_id": match_id, "date": date, "gender": gender, "player": people.get(name, name),
                            "name": name, "team": team, **s})
        for name, s in bowl.items():
            bowling.append({"match_id": match_id, "date": date, "gender": gender, "player": people.get(name, name),
                            "name": name, **s})
    return ParsedMatch(match_id, reason == "", reason, balls, batting, bowling)


def load_dir(path: Path) -> Iterable[ParsedMatch]:
    for f in sorted(path.glob("*.json")):
        with f.open() as fh:
            yield parse_match(f.stem, json.load(fh))


def build_tables(path: Path) -> tuple[pd.DataFrame, pd.DataFrame, pd.DataFrame, dict]:
    """Returns (ball states of win-model-eligible matches, batting innings, bowling figures, exclusion counts)."""
    balls, batting, bowling, excluded = [], [], [], {}
    for m in load_dir(path):
        batting += m.batting
        bowling += m.bowling
        if m.usable_for_win_model:
            balls += m.balls
        else:
            excluded[m.reason] = excluded.get(m.reason, 0) + 1
    to_df = lambda rows: pd.DataFrame(rows).assign(date=lambda d: pd.to_datetime(d["date"]))  # noqa: E731
    return to_df(balls), to_df(batting), to_df(bowling), excluded
