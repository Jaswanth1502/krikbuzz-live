"""Career aggregation and naming on small hand-written matches (synthetic, not real data)."""

from tests.test_cricsheet import MATCH, d
from training.player_careers import add_match, directory, display_name, format_of, match_figures, merge, new_career

IDS = {n: f"id-{n}" for n in ("a1", "a2", "a3", "b1", "b2", "b3", "b4")}


def career_match(**info):
    base = {**MATCH["info"], "team_type": "international", "registry": {"people": IDS},
            "players": {"A": ["a1", "a2", "a3"], "B": ["b1", "b2", "b3", "b4"]}}
    return {"info": {**base, **info}, "innings": MATCH["innings"]}


def test_adds_up_matches_runs_and_wickets_per_format():
    careers, people = {}, {}
    add_match(career_match(), careers, people)
    add_match(career_match(dates=["2026-01-01"], team_type="club", event={"name": "Women's Premier League"}), careers, people)
    c = careers["id-a1", "T20I"]
    assert (c["matches"], c["runs"], c["balls"], c["outs"], c["fours"], c["highest_not_out"]) == (1, 4, 2, 1, 1, 0)
    b = careers["id-b1", "T20I"]
    assert (b["bowl_balls"], b["bowl_runs"], b["wickets"], b["best_wickets"], b["best_runs"]) == (3, 5, 1, 1, 5)
    assert careers["id-b4", "T20I"]["bat_innings"] == 1  # non-striker who faced no ball still had an innings
    assert ("id-a1", "WPL") in careers
    assert people["id-a1"]["country"] == ("2025-01-01", "A") and people["id-a1"]["team"][0] == "2026-01-01"


def test_retired_hurt_is_not_out_and_super_overs_do_not_count():
    hurt = [{"team": "A", "overs": [{"over": 0, "deliveries": [d("a1", "b1", "a2", bat=3, wicket="retired hurt")]}]},
            {"team": "A", "super_over": True, "overs": [{"over": 0, "deliveries": [d("a1", "b1", "a2", bat=6)]}]}]
    batting, bowling = match_figures(MATCH["info"], hurt)
    assert batting[0] == ("a1", 3, 1, 0, 0, False) and bowling == [("b1", 1, 3, 0)]


def test_merge_keeps_the_best_figures():
    a, b = new_career(), new_career()
    a.update(matches=1, best_wickets=3, best_runs=20, highest=50, highest_not_out=0, first_match="2020", last_match="2020")
    b.update(matches=2, best_wickets=3, best_runs=12, highest=50, highest_not_out=1, first_match="2019", last_match="2021")
    merge(a, b)
    assert (a["matches"], a["best_wickets"], a["best_runs"], a["highest_not_out"]) == (3, 3, 12, 1)
    assert (a["first_match"], a["last_match"]) == ("2019", "2021")


def test_formats_do_not_overlap():
    def fmt(match_type, team_type, event=None):
        return format_of({"match_type": match_type, "team_type": team_type, "event": {"name": event}})
    assert fmt("T20", "international") == "T20I"
    assert fmt("T20", "club", "Indian Premier League") == "IPL"
    assert fmt("T20", "club", "SA20") == "OTHER_T20"
    assert fmt("MDM", "club") == "OTHER_FIRST_CLASS"


def test_names_are_expanded_only_when_surname_and_initial_agree():
    assert display_name("V Kohli", ["Virat Kohli"]) == "Virat Kohli"
    assert display_name("SPD Smith", ["S Smith", "Steven Smith", "Steve Smith"]) == "Steve Smith"
    assert display_name("SL Malinga", ["Lasith Malinga"]) == "Lasith Malinga"
    assert display_name("PJ Cummins", ["Anderson Cummins", "Pat Cummins"]) == "Pat Cummins"
    assert display_name("MS Dhoni", ["M S Dhoni"]) == "MS Dhoni"
    assert display_name("Mahmudullah", ["Mahmudullah Riyad"]) == "Mahmudullah"


def test_directory_keeps_every_other_name_as_an_alias():
    people = {"x": {"gender": "male", "country": ("2020-01-01", "India"), "team": ("2021-01-01", "Mumbai Indians")}}
    rows = directory({("x", "ODI"): {"matches": 2}, ("x", "IPL"): {"matches": 3}}, people,
                     [{"identifier": "x", "name": "SA Yadav", "key_cricinfo": "446507"}], [{"identifier": "x", "name": "S Yadav"}],
                     [{"identifier": "x", "full_name": "Suryakumar Yadav", "aliases": "SKY"}])
    assert rows == [{"external_id": "x", "full_name": "Suryakumar Yadav", "aliases": "SA Yadav | S Yadav | SKY",
                     "gender": "male", "country": "India", "latest_team": "Mumbai Indians", "career_matches": 5,
                     "cricinfo_id": "446507"}]
