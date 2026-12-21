from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health():
    resp = client.get("/health")
    assert resp.status_code == 200
    assert resp.json()["status"] == "UP"


def test_models_report_real_status():
    models = {m["name"]: m for m in client.get("/models").json()}
    assert set(models) == {"win_probability", "player_performance", "turning_point"}
    for name in ("win_probability", "player_performance"):
        assert models[name]["trained"] and models[name]["evaluated"]
        assert models[name]["test_metrics"]
        assert "Cricsheet" in models[name]["dataset"]["source"]
    assert models["turning_point"]["trained"] is False and models["turning_point"]["evaluated"] is False


def win(**kw):
    body = {"innings": 2, "runs": 100, "wickets": 3, "legalBalls": 90, "target": 150} | kw
    return client.post("/v1/win-probability", json=body)


def test_win_probability_behaves_like_cricket():
    p = lambda **kw: win(**kw).json()["battingTeamWinProbability"]  # noqa: E731
    assert 0 < p() < 1
    assert p(runs=120) > p(runs=100)          # closer to the target
    assert p(wickets=7) < p(wickets=3)        # more wickets down
    assert p(runs=150) == 1.0                 # target reached
    assert p(wickets=10) == 0.0               # all out short
    assert p(runs=0, wickets=0, legalBalls=1, target=120) > p(runs=0, wickets=0, legalBalls=1, target=220)
    first = client.post("/v1/win-probability", json={"innings": 1, "runs": 60, "wickets": 0, "legalBalls": 36}).json()
    assert 0 < first["battingTeamWinProbability"] < 1 and first["modelVersion"]


def test_win_probability_refuses_unsupported_input():
    assert win(oversPerInnings=50).status_code == 422
    assert win(target=None).status_code == 422
    assert win(wickets=11).status_code == 422


def test_turning_points_find_the_collapse():
    states = []
    for i in range(1, 61):  # chase of 160: going well, then 4 quick wickets
        wk = 1 if i < 40 else 1 + min(4, (i - 39))
        states.append({"sequence": i, "innings": 2, "runs": i * 2 if i < 40 else 78, "wickets": wk,
                       "legalBalls": i, "target": 160, "battingSide": "AWAY"})
    r = client.post("/v1/turning-points", json={"states": states, "top": 3, "minSwing": 0.02}).json()
    assert len(r["series"]) == 60 and r["evaluated"] is False
    assert r["turningPoints"], "expected at least one swing"
    assert {tp["sequence"] for tp in r["turningPoints"]} <= set(range(40, 45))
    assert all(tp["swing"] > 0 for tp in r["turningPoints"])  # wickets help the home (bowling) side


def test_player_performance():
    good = [{"runs": 60, "balls": 40, "out": True}] * 10
    poor = [{"runs": 5, "balls": 8, "out": True}] * 10
    g = client.post("/v1/player-performance/batter", json={"battingPosition": 3, "history": good}).json()
    b = client.post("/v1/player-performance/batter", json={"battingPosition": 3, "history": poor}).json()
    assert g["expected"] > b["expected"] and g["metric"] == "RUNS" and g["testMae"] > 0
    new = client.post("/v1/player-performance/batter", json={"battingPosition": 9}).json()
    assert new["expected"] >= 0
    w = client.post("/v1/player-performance/bowler",
                    json={"history": [{"balls": 24, "runs": 20, "wickets": 2}] * 10}).json()
    assert w["metric"] == "WICKETS" and w["expected"] > 0
