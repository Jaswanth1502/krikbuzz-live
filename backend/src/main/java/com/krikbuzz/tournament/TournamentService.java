package com.krikbuzz.tournament;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.tournament.TournamentDtos.TournamentRequest;
import com.krikbuzz.tournament.TournamentDtos.TournamentResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TournamentService {

    private final TournamentRepository tournaments;

    public TournamentService(TournamentRepository tournaments) {
        this.tournaments = tournaments;
    }

    public Page<TournamentResponse> list(Pageable pageable) {
        return tournaments.findAll(pageable).map(TournamentResponse::from);
    }

    public TournamentResponse get(long id) {
        return TournamentResponse.from(require(id));
    }

    public Tournament require(long id) {
        return tournaments.findById(id).orElseThrow(() -> new ResourceNotFoundException("Tournament", id));
    }

    @Transactional
    public TournamentResponse create(TournamentRequest req) {
        Tournament t = new Tournament();
        apply(t, req);
        return TournamentResponse.from(tournaments.save(t));
    }

    @Transactional
    public TournamentResponse update(long id, TournamentRequest req) {
        Tournament t = require(id);
        apply(t, req);
        return TournamentResponse.from(t);
    }

    private static void apply(Tournament t, TournamentRequest req) {
        t.setName(req.name().trim());
        t.setFormat(req.format());
        t.setStartDate(req.startDate());
        t.setEndDate(req.endDate());
    }
}
