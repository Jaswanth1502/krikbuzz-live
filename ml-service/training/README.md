# training

```bash
python -m training.download                       # Cricsheet t20s_json -> datasets/raw/ (git-ignored)
python -m training.win_probability --data datasets/raw/t20s_json
python -m training.player_performance --data datasets/raw/t20s_json
```

## Real players for the Players page

```bash
python -m training.player_careers --refresh   # needs only Python; writes backend/src/main/resources/players/*.csv.gz
```

Run it to bring career totals up to date, then commit the two files. The backend loads them once after it starts.
Full names that Cricsheet does not have (it writes "SA Yadav") go in `datasets/player_names.csv`.

## Models

Each training run writes `models/<name>/<timestamp>/` and updates `models/<name>/LATEST`. Results: `evaluation/MODEL_REPORT.md`.
