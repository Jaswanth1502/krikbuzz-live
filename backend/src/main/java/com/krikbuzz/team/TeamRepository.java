package com.krikbuzz.team;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TeamRepository extends JpaRepository<Team, Long> {

    Optional<Team> findByExternalSourceAndExternalId(String externalSource, String externalId);

    Page<Team> findByNameContainingIgnoreCaseOrShortNameIgnoreCase(String name, String shortName, Pageable pageable);
}
