package com.krikbuzz.player;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PlayerRepository extends JpaRepository<Player, Long>, JpaSpecificationExecutor<Player> {

    @EntityGraph(attributePaths = "team")
    List<Player> findByTeamIdOrderByFullNameAsc(Long teamId);

    @Override
    @EntityGraph(attributePaths = "team")
    Page<Player> findAll(Specification<Player> spec, Pageable pageable);

    /** Players stored with initials only ("SA Yadav") whose first initial and surname fit a full name that was typed. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM players
            WHERE full_name ~ '^[A-Z]{1,5} ' AND search_names LIKE :initial || '%' AND search_names LIKE '% ' || :surname || '%'
            ORDER BY career_matches DESC, full_name, id""", countQuery = """
            SELECT count(*) FROM players
            WHERE full_name ~ '^[A-Z]{1,5} ' AND search_names LIKE :initial || '%' AND search_names LIKE '% ' || :surname || '%'""")
    Page<Player> findByInitialAndSurname(String initial, String surname, Pageable pageable);

    long countByTeamId(Long teamId);

    Optional<Player> findByExternalSourceAndExternalId(String externalSource, String externalId);
}
