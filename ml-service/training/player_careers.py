"""Build the player directory the backend loads: real names and career totals from every Cricsheet match.

Reads all_json.zip without unpacking it, plus Cricsheet's people register (people.csv, names.csv), and writes two
gzipped CSV files that PlayerDirectoryImporter copies into PostgreSQL. Data licence: ODC-BY 1.0, credit Cricsheet.

Usage: python -m training.player_careers            # downloads what is missing, then builds
       python -m training.player_careers --refresh  # downloads the newest data first
"""

from __future__ import annotations

import argparse
import csv
import gzip
import io
import json
import os
import re
import urllib.request
import zipfile
from collections import defaultdict
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from training.cricsheet import BOWLER_WICKETS

ROOT = Path(__file__).resolve().parent.parent
RAW = ROOT / "datasets" / "raw"
OVERRIDES = ROOT / "datasets" / "player_names.csv"
OUT = ROOT.parent / "backend" / "src" / "main" / "resources" / "players"
SOURCES = {
    "all_json.zip": "https://cricsheet.org/downloads/all_json.zip",
    "people.csv": "https://cricsheet.org/register/people.csv",
    "names.csv": "https://cricsheet.org/register/names.csv",
}
OFFICIAL = {"Test": "TEST", "ODI": "ODI", "T20": "T20I"}
OTHER = {"Test": "OTHER_FIRST_CLASS", "MDM": "OTHER_FIRST_CLASS", "ODI": "OTHER_ONE_DAY", "ODM": "OTHER_ONE_DAY",
         "T20": "OTHER_T20", "IT20": "OTHER_T20"}
LEAGUES = {"Indian Premier League": "IPL", "Women's Premier League": "WPL"}
NOT_OUT = {"retired hurt", "retired not out"}
NOT_A_COUNTRY = re.compile(r"\bXI\b")

PLAYER_COLUMNS = ["external_id", "full_name", "aliases", "gender", "country", "latest_team", "career_matches",
                  "cricinfo_id"]
CAREER_COLUMNS = ["external_id", "format", "matches", "first_match", "last_match",
                  "bat_innings", "runs", "balls", "outs", "fours", "sixes", "highest", "highest_not_out", "hundreds",
                  "fifties", "bowl_innings", "bowl_balls", "bowl_runs", "wickets", "best_wickets", "best_runs"]


def format_of(info: dict) -> str:
    if info.get("team_type") == "international" and info["match_type"] in OFFICIAL:
        return OFFICIAL[info["match_type"]]
    if info["match_type"] == "T20":
        return LEAGUES.get(info.get("event", {}).get("name"), "OTHER_T20")
    return OTHER[info["match_type"]]


def match_figures(info: dict, innings: list[dict]) -> tuple[list[tuple], list[tuple]]:
    """Batting innings (name, runs, balls, fours, sixes, out) and bowling innings (name, balls, runs, wickets)."""
    batting, bowling = [], []
    for inn in innings:
        if inn.get("super_over"):
            continue
        bat: dict[str, list] = defaultdict(lambda: [0, 0, 0, 0, False])
        bowl: dict[str, list] = defaultdict(lambda: [0, 0, 0])
        for over in inn.get("overs", []):
            for d in over["deliveries"]:
                runs, extras = d["runs"], d.get("extras", {})
                wide, no_ball = "wides" in extras, "noballs" in extras
                b = bat[d["batter"]]
                bat[d["non_striker"]]  # at the crease: an innings even without facing a ball
                b[0] += runs["batter"]
                b[1] += not wide
                if not runs.get("non_boundary"):
                    b[2] += runs["batter"] == 4
                    b[3] += runs["batter"] == 6
                w = bowl[d["bowler"]]
                w[0] += not (wide or no_ball)
                w[1] += runs["batter"] + extras.get("wides", 0) + extras.get("noballs", 0)
                for wicket in d.get("wickets", []):
                    if wicket["kind"] not in NOT_OUT:
                        bat[wicket["player_out"]][4] = True
                    w[2] += wicket["kind"] in BOWLER_WICKETS
        batting += [(name, *v) for name, v in bat.items()]
        bowling += [(name, *v) for name, v in bowl.items()]
    return batting, bowling


def new_career() -> dict:
    return dict.fromkeys(CAREER_COLUMNS[5:], 0) | {
        "matches": 0, "first_match": "9999", "last_match": "", "best_wickets": -1, "highest": -1}


def add_batting(c: dict, runs: int, balls: int, fours: int, sixes: int, out: bool) -> None:
    c["bat_innings"] += 1
    c["runs"] += runs
    c["balls"] += balls
    c["fours"] += fours
    c["sixes"] += sixes
    c["outs"] += out
    c["hundreds"] += runs >= 100
    c["fifties"] += 50 <= runs < 100
    c["highest"], c["highest_not_out"] = max((c["highest"], c["highest_not_out"]), (runs, int(not out)))


def add_bowling(c: dict, balls: int, runs: int, wickets: int) -> None:
    c["bowl_innings"] += 1
    c["bowl_balls"] += balls
    c["bowl_runs"] += runs
    c["wickets"] += wickets
    if (wickets, -runs) > (c["best_wickets"], -c["best_runs"]):
        c["best_wickets"], c["best_runs"] = wickets, runs


def merge(into: dict, c: dict) -> None:
    into["first_match"] = min(into["first_match"], c["first_match"])
    into["last_match"] = max(into["last_match"], c["last_match"])
    into["highest"], into["highest_not_out"] = max((into["highest"], into["highest_not_out"]),
                                                   (c["highest"], c["highest_not_out"]))
    best = max((into["best_wickets"], -into["best_runs"]), (c["best_wickets"], -c["best_runs"]))
    into["best_wickets"], into["best_runs"] = best[0], -best[1]
    for k in ("matches", "bat_innings", "runs", "balls", "outs", "fours", "sixes", "hundreds", "fifties",
              "bowl_innings", "bowl_balls", "bowl_runs", "wickets"):
        into[k] += c[k]


def add_match(data: dict, careers: dict, people: dict) -> None:
    """careers: (person id, format) -> totals. people: person id -> gender and (date, name) of the latest teams."""
    info = data["info"]
    ids, date, fmt = info["registry"]["people"], info["dates"][0], format_of(info)
    for team, names in info["players"].items():
        for name in names:
            c = careers.setdefault((ids[name], fmt), new_career())
            c["matches"] += 1
            c["first_match"] = min(c["first_match"], date)
            c["last_match"] = max(c["last_match"], date)
            p = people.setdefault(ids[name], {"gender": info["gender"], "country": ("", ""), "team": ("", "")})
            if fmt in OFFICIAL.values() and not NOT_A_COUNTRY.search(team):
                p["country"] = max(p["country"], (date, team))
            p["team"] = max(p["team"], (date, team))
    batting, bowling = match_figures(info, data.get("innings", []))
    for name, *figures in batting:
        add_batting(careers.setdefault((ids[name], fmt), new_career()), *figures)
    for name, *figures in bowling:
        add_bowling(careers.setdefault((ids[name], fmt), new_career()), *figures)


def _read_chunk(zip_path: Path, names: list[str]) -> tuple[dict, dict]:
    careers, people = {}, {}
    with zipfile.ZipFile(zip_path) as z:
        for name in names:
            add_match(json.loads(z.read(name)), careers, people)
    return careers, people


def aggregate(zip_path: Path) -> tuple[dict, dict]:
    with zipfile.ZipFile(zip_path) as z:
        names = sorted(n for n in z.namelist() if n.endswith(".json"))
    chunks = [names[i::32] for i in range(32)]
    careers, people = {}, {}
    with ProcessPoolExecutor(os.cpu_count()) as pool:
        for part_careers, part_people in pool.map(_read_chunk, [zip_path] * len(chunks), chunks):
            for key, c in part_careers.items():
                merge(careers.setdefault(key, new_career()), c)
            for pid, p in part_people.items():
                q = people.setdefault(pid, p)
                q["country"], q["team"] = max(q["country"], p["country"]), max(q["team"], p["team"])
    return careers, people


def has_forename(name: str) -> bool:
    """'Virat Kohli' has one; 'V Kohli', 'MS Dhoni' and the single name 'Mahmudullah' do not."""
    words = name.split()
    return len(words) > 1 and len(words[0]) > 2 and not words[0].isupper()


def display_name(register_name: str, variants: list[str]) -> str:
    """Cricsheet writes 'V Kohli'; use the register's own 'Virat Kohli' when surname and an initial agree."""
    words = register_name.split()
    if len(words) < 2 or not words[0].isupper():
        return register_name
    surname = " ".join(words[1:]).lower()
    full = [v for v in variants if has_forename(v) and v.lower().endswith(" " + surname) and v[0] in words[0]]
    # the forename for the first initial is the usual one; then the shortest form (Steve before Steven)
    return min(full, key=lambda v: (v[0] != words[0][0], len(v), v), default=register_name)


def read_csv(path: Path) -> list[dict]:
    with path.open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def directory(careers: dict, people: dict, register: list[dict], variants: list[dict],
              overrides: list[dict]) -> list[dict]:
    names = {r["identifier"]: r["name"] for r in register}
    cricinfo = {r["identifier"]: r["key_cricinfo"] for r in register}
    other_names, matches = defaultdict(list), defaultdict(int)
    for r in variants:
        other_names[r["identifier"]].append(r["name"])
    for (pid, _), c in careers.items():
        matches[pid] += c["matches"]
    chosen = {r["identifier"]: r for r in overrides}
    rows = []
    for pid, p in sorted(people.items()):
        register_name, known = names[pid], other_names[pid]
        full = display_name(register_name, known)
        if pid in chosen:
            full = chosen[pid]["full_name"]
            known = known + [a for a in chosen[pid]["aliases"].split("|") if a]
        aliases = [n for n in dict.fromkeys([register_name, *known]) if n != full]
        rows.append({"external_id": pid, "full_name": full, "aliases": " | ".join(aliases), "gender": p["gender"],
                     "country": p["country"][1], "latest_team": p["team"][1], "career_matches": matches[pid],
                     "cricinfo_id": cricinfo[pid]})
    return rows


def write_csv_gz(path: Path, columns: list[str], rows: list[dict]) -> None:
    text = io.StringIO()
    w = csv.DictWriter(text, columns, lineterminator="\n")
    w.writeheader()
    w.writerows(rows)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(gzip.compress(text.getvalue().encode(), 9, mtime=0))  # mtime=0: same data, same file
    print(f"{path.name}: {len(rows)} rows, {path.stat().st_size // 1024} KB")


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--refresh", action="store_true", help="download the source files again")
    args = p.parse_args()
    RAW.mkdir(parents=True, exist_ok=True)
    for name, url in SOURCES.items():
        if args.refresh or not (RAW / name).exists():
            print(f"Downloading {url}")
            urllib.request.urlretrieve(url, RAW / name)

    careers, people = aggregate(RAW / "all_json.zip")
    rows = directory(careers, people, read_csv(RAW / "people.csv"), read_csv(RAW / "names.csv"), read_csv(OVERRIDES))
    write_csv_gz(OUT / "players.csv.gz", PLAYER_COLUMNS, rows)
    career_rows = []
    for (pid, fmt), c in sorted(careers.items()):
        c = {k: max(v, 0) if isinstance(v, int) else v for k, v in c.items()}
        career_rows.append({"external_id": pid, "format": fmt, **c})
    write_csv_gz(OUT / "careers.csv.gz", CAREER_COLUMNS, career_rows)


if __name__ == "__main__":
    main()
