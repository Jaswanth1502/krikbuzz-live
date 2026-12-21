package com.krikbuzz.match;

import com.krikbuzz.delivery.Delivery;
import com.krikbuzz.delivery.DeliveryRepository;
import com.krikbuzz.delivery.ExtrasType;
import com.krikbuzz.innings.Innings;
import com.krikbuzz.innings.InningsRepository;
import com.krikbuzz.innings.InningsStatus;
import com.krikbuzz.player.Player;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoringEvent;
import com.krikbuzz.team.Team;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the relational read model (innings, deliveries) in step with the event log, inside the same
 * transaction as the event itself. These tables serve scorecards, analytics and ML features.
 */
@Component
public class MatchProjector {

    private final InningsRepository innings;
    private final DeliveryRepository deliveries;
    private final EntityManager em;

    public MatchProjector(InningsRepository innings, DeliveryRepository deliveries, EntityManager em) {
        this.innings = innings;
        this.deliveries = deliveries;
        this.em = em;
    }

    /** Position of the next ball, read from the state <em>before</em> the delivery is applied. */
    public record BallPosition(int overNumber, int ballInOver) {
        public static BallPosition before(MatchScoreState s) {
            MatchScoreState.Innings in = s.current();
            return in == null ? null : new BallPosition(in.legalBalls / 6, in.currentOver.size() + 1);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void project(Match match, MatchEvent stored, ScoringEvent event, MatchScoreState after, BallPosition pos) {
        switch (event) {
            case ScoringEvent.InningsStarted e -> createInnings(match, after.current());
            case ScoringEvent.Delivery d -> {
                Innings row = syncInnings(match, after.current());
                insertDelivery(row, stored, d, pos);
            }
            case ScoringEvent.BatterIn b -> { }
            case ScoringEvent.MatchStarted m -> { }
        }
    }

    private void createInnings(Match match, MatchScoreState.Innings in) {
        Innings row = new Innings();
        row.setMatch(match);
        row.setInningsNumber((short) in.number);
        row.setBattingTeam(em.getReference(Team.class, in.battingTeamId));
        row.setBowlingTeam(em.getReference(Team.class, in.bowlingTeamId));
        row.setTarget(in.target);
        row.setStatus(InningsStatus.IN_PROGRESS);
        innings.save(row);
    }

    private Innings syncInnings(Match match, MatchScoreState.Innings in) {
        Innings row = innings.findByMatchIdAndInningsNumber(match.getId(), (short) in.number)
                .orElseThrow(() -> new IllegalStateException("Innings " + in.number + " row missing"));
        row.setRuns(in.runs);
        row.setWickets((short) in.wickets);
        row.setLegalBalls(in.legalBalls);
        row.setExtras(in.extras.total());
        if (in.completed) row.setStatus(InningsStatus.COMPLETED);
        return row;
    }

    private void insertDelivery(Innings row, MatchEvent stored, ScoringEvent.Delivery d, BallPosition pos) {
        ExtrasType x = d.extrasType();
        boolean penalty = x == ExtrasType.WIDE || x == ExtrasType.NO_BALL;
        Delivery del = new Delivery();
        del.setInnings(row);
        del.setMatchEvent(stored);
        del.setOverNumber(pos.overNumber());
        del.setBallInOver((short) pos.ballInOver());
        del.setLegal(!penalty);
        del.setBatter(em.getReference(Player.class, d.strikerId()));
        del.setNonStriker(em.getReference(Player.class, d.nonStrikerId()));
        del.setBowler(em.getReference(Player.class, d.bowlerId()));
        del.setRunsBatter((short) d.batRuns());
        del.setExtrasType(x);
        del.setExtrasRuns((short) (d.extraRuns() + (penalty ? 1 : 0)));
        del.setWicket(d.wicketType() != null);
        del.setWicketType(d.wicketType());
        del.setDismissedPlayer(d.dismissedId() == null ? null : em.getReference(Player.class, d.dismissedId()));
        deliveries.save(del);
    }
}
