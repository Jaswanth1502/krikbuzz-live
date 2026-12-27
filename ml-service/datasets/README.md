# datasets

`player_names.csv` is written by hand: full names of well-known players whom Cricsheet lists by initials.

Ball-by-ball data comes from Cricsheet (https://cricsheet.org), licensed under the Open Data Commons Attribution
License (ODC-BY 1.0). It is downloaded by `python -m training.download` into `raw/`, which is git-ignored. The
model metadata records the archive's SHA-256 so a model can be traced to the exact data it was trained on.
