package com.krikbuzz.innings;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface InningsRepository extends JpaRepository<Innings, Long> {

    List<Innings> findByMatchIdOrderByInningsNumberAsc(Long matchId);
}
