package com.krikbuzz.player;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    @EntityGraph(attributePaths = "team")
    List<Player> findByTeamIdOrderByFullNameAsc(Long teamId);

    @EntityGraph(attributePaths = "team")
    Page<Player> findByFullNameContainingIgnoreCase(String name, Pageable pageable);

    @EntityGraph(attributePaths = "team")
    Page<Player> findAllBy(Pageable pageable);

    long countByTeamId(Long teamId);

    Optional<Player> findByExternalSourceAndExternalId(String externalSource, String externalId);
}
