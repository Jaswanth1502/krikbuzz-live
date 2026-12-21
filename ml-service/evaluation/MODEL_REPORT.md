# ML model report

All numbers below are copied from the `metadata.json` files written by the training scripts. Data: Cricsheet
international T20 ball-by-ball files (`t20s_json`, 5951 matches, archive sha256
`5ecf90a6cfc99125…`), licensed ODC-BY 1.0. Credit: data from [Cricsheet](https://cricsheet.org).

The split is by date. Training uses matches before 2024, validation (early stopping only) uses 2024, and the test
set is 2025 onwards. No test-period match was used for fitting or for choosing the model.

## Win probability (`win_probability` 20261221-195830)

This gives the chance that the batting side wins, after every delivery of a 20-over match. It uses two XGBoost
classifiers with monotonic constraints. Eligible matches: 5412
(train 2718, validation 891, test 1803).

Excluded: no winner (tie / no result) (170), decided by D/L (195), reduced-overs chase (152), not a 20-over match (18), decided by Awarded (4).

**First innings** (test deliveries: 226130)

| Model | Log loss | Brier | ROC AUC | Accuracy |
|---|---|---|---|---|
| XGBoost (this model) | 0.5722 | 0.1966 | 0.7648 | 0.689 |
| Logistic regression baseline | 0.5777 | 0.1984 | 0.7604 | 0.6848 |
| Constant prior baseline | 0.6941 | 0.2505 | 0.5 | 0.4767 |

**Chase** (test deliveries: 192720)

| Model | Log loss | Brier | ROC AUC | Accuracy |
|---|---|---|---|---|
| XGBoost (this model) | 0.3074 | 0.0988 | 0.9398 | 0.8582 |
| Logistic regression baseline | 0.3087 | 0.0994 | 0.9397 | 0.8543 |
| Constant prior baseline | 0.6956 | 0.2512 | 0.5 | 0.4322 |

Interpretation: the model is far better than guessing. It is only slightly better than a logistic regression on the
same inputs, so most of the signal is the score state itself. The calibration tables in `metadata.json` show
predicted and observed rates within a few points in most bins. In the chase, the middle bins are
over-confident by about 3 to 5 points.

## Player performance (`player_performance` 20261221-195336)

This gives expected runs in a batter's next innings and expected wickets in a bowler's next spell. It uses only
that player's earlier T20I innings, with Poisson XGBoost regression.

| Target | Model MAE | Model RMSE | Career-mean MAE | Career-mean RMSE | Global-mean MAE | Global-mean RMSE |
|---|---|---|---|---|---|---|
| Batter runs (31653 test innings) | 11.2012 | 15.9784 | 11.4407 | 16.5991 | 13.0674 | 17.6967 |
| Bowler wickets (23627 test spells) | 0.8108 | 1.0426 | 0.8487 | 1.0909 | 0.8077 | 1.0539 |

Interpretation: the batter model beats both baselines, but only modestly. The bowler model has lower RMSE than
both baselines, but its MAE is about the same as always predicting the average. Single-innings outcomes are very
noisy, and these numbers should be shown as rough expectations, not forecasts.

## Turning points

These are not a trained model. They are the largest swings (at least 0.08) between consecutive win-probability
values, so they have no accuracy metric of their own and are reported as `evaluated: false`.

## Known limitations

- No team-strength, venue, pitch or player features: two very different sides in the same score state get the same probability.
- Trained on international T20s only (men and women); not valid for other formats or reduced-overs games.
- Ties, no-results and D/L or awarded results are excluded from training.
- Uses only the player's own past T20I numbers: no opposition, venue, conditions or match situation.
- Batting position is an input; for a batter who has not batted yet the caller must supply the expected one.
- Runs and wickets in a single T20 innings are very noisy; expect large errors for any individual game.
- With no team-strength input, an early wicket moves the probability a lot (about 0.1 to 0.15 in the first
  over). In this data, early wickets often mean the weaker side is batting.
- The backend sends every match as men's (`gender=male`) because teams have no gender field yet.
