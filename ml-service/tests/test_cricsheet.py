"""Parser tests on a small hand-written match in Cricsheet's documented JSON format (synthetic, not real data)."""

from training.cricsheet import parse_match


def d(batter, bowler, non_striker, bat=0, extras=0, extras_kind=None, wicket=None):
    out = {"batter": batter, "bowler": bowler, "non_striker": non_striker,
           "runs": {"batter": bat, "extras": extras, "total": bat + extras}}
    if extras_kind:
        out["extras"] = {extras_kind: extras}
    if wicket:
        out["wickets"] = [{"kind": wicket, "player_out": batter}]
    return out


MATCH = {
    "meta": {"data_version": "1.3.0"},
    "info": {"balls_per_over": 6, "dates": ["2025-01-01"], "gender": "female", "match_type": "T20", "overs": 20,
             "teams": ["A", "B"], "outcome": {"winner": "B", "by": {"wickets": 9}},
             "registry": {"people": {"a1": "id-a1", "a2": "id-a2", "b1": "id-b1"}}},
    "innings": [
        {"team": "A", "overs": [{"over": 0, "deliveries": [
            d("a1", "b1", "a2", bat=4), d("a1", "b1", "a2", extras=1, extras_kind="wides"),
            d("a1", "b1", "a2", wicket="bowled"), d("a2", "b1", "a3", extras=2, extras_kind="legbyes")]}]},
        {"team": "B", "target": {"overs": 20, "runs": 8}, "overs": [{"over": 0, "deliveries": [
            d("b2", "a1", "b3", bat=6), d("b2", "a1", "b3", wicket="run out"), d("b3", "a1", "b4", bat=2)]}]},
    ],
}


def test_parse_counts_runs_legal_balls_and_wickets():
    m = parse_match("x", MATCH)
    assert m.usable_for_win_model
    first = [b for b in m.balls if b["innings"] == 1]
    assert [b["runs"] for b in first] == [4, 5, 5, 7]
    assert [b["legal_balls"] for b in first] == [1, 1, 2, 3]
    assert first[-1]["wickets"] == 1 and first[0]["batting_team_won"] == 0
    second = [b for b in m.balls if b["innings"] == 2]
    assert second[0]["target"] == 8 and second[-1]["batting_team_won"] == 1

    a1 = next(b for b in m.batting if b["name"] == "a1")
    assert (a1["runs"], a1["balls"], a1["out"], a1["player"]) == (4, 2, True, "id-a1")  # wide not a ball faced
    bowler_b1 = next(b for b in m.bowling if b["name"] == "b1")
    assert (bowler_b1["balls"], bowler_b1["runs"], bowler_b1["wickets"]) == (3, 5, 1)  # leg byes not charged
    bowler_a1 = next(b for b in m.bowling if b["name"] == "a1")
    assert bowler_a1["wickets"] == 0  # run out is not a bowler's wicket


def test_excludes_matches_the_win_model_cannot_learn_from():
    tie = {**MATCH, "info": {**MATCH["info"], "outcome": {"result": "tie"}}}
    assert parse_match("t", tie).reason.startswith("no winner")
    dl = {**MATCH, "info": {**MATCH["info"], "outcome": {"winner": "B", "method": "D/L"}}}
    assert "D/L" in parse_match("d", dl).reason
