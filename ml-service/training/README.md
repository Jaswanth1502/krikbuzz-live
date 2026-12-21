# training

```bash
python -m training.download                       # Cricsheet t20s_json -> datasets/raw/ (git-ignored)
python -m training.win_probability --data datasets/raw/t20s_json
python -m training.player_performance --data datasets/raw/t20s_json
```

Each run writes `models/<name>/<timestamp>/` and updates `models/<name>/LATEST`. Results: `evaluation/MODEL_REPORT.md`.
