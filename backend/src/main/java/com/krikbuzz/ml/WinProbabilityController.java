package com.krikbuzz.ml;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.prediction.WinPrediction;
import com.krikbuzz.prediction.WinPredictionRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Stored win-probability series for a match and the biggest swings in it (turning points). */
@RestController
public class WinProbabilityController {

    static final double MIN_SWING = 0.08;
    static final int TOP = 5;

    private final WinPredictionRepository predictions;
    private final MatchRepository matches;
    private final MlClient ml;

    public WinProbabilityController(WinPredictionRepository predictions, MatchRepository matches, MlClient ml) {
        this.predictions = predictions;
        this.matches = matches;
        this.ml = ml;
    }

    public record Point(long sequence, double homeWinProbability) {
    }

    public record TurningPoint(long sequence, double before, double after, double swing) {
    }

    public record WinProbabilityView(boolean available, String note, String modelVersion, boolean evaluated,
                                     Point latest, List<Point> series, List<TurningPoint> turningPoints) {
    }

    @GetMapping("/api/v1/matches/{matchId}/win-probability")
    @Transactional(readOnly = true)
    public WinProbabilityView get(@PathVariable long matchId) {
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
        List<WinPrediction> rows = predictions.findByMatchIdOrderByEventSequenceAsc(matchId);
        if (rows.isEmpty()) {
            String note = ml.isEnabled() ? "No win probability yet (only 20-over matches, from the first score while live)"
                    : "ML service is not configured";
            return new WinProbabilityView(false, note, null, false, null, List.of(), List.of());
        }
        String version = rows.getLast().getModelVersion();
        List<Point> series = rows.stream().filter(r -> r.getModelVersion().equals(version))
                .map(r -> new Point(r.getEventSequence(), r.getHomeWinProb().doubleValue())).toList();
        return new WinProbabilityView(true, "Model trained on Cricsheet international T20 data; no team-strength inputs",
                version, rows.getLast().isEvaluated(), series.getLast(), series, turningPoints(series));
    }

    /** Same rule as the ML service's /v1/turning-points: largest swings between consecutive points. */
    static List<TurningPoint> turningPoints(List<Point> series) {
        List<TurningPoint> out = new ArrayList<>();
        for (int i = 1; i < series.size(); i++) {
            double d = series.get(i).homeWinProbability() - series.get(i - 1).homeWinProbability();
            if (Math.abs(d) >= MIN_SWING) {
                out.add(new TurningPoint(series.get(i).sequence(), series.get(i - 1).homeWinProbability(),
                        series.get(i).homeWinProbability(), Math.round(d * 10000) / 10000.0));
            }
        }
        out.sort(Comparator.comparingDouble((TurningPoint t) -> Math.abs(t.swing())).reversed());
        return out.subList(0, Math.min(TOP, out.size()));
    }
}
