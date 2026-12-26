package com.krikbuzz.video;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/** Where a whole series can be watched officially when its video may not be shown inside Krikbuzz. */
@Entity
@Table(name = "official_watch_links")
public class OfficialWatchLink {

    @Id
    @Column(name = "tournament_id")
    private Long tournamentId;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(nullable = false)
    private String url;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OfficialWatchLink() {
    }

    public OfficialWatchLink(Long tournamentId) {
        this.tournamentId = tournamentId;
    }

    public void update(OfficialService.Link link) {
        this.name = link.name();
        this.url = link.url();
    }

    public Long getTournamentId() { return tournamentId; }
    public String getName() { return name; }
    public String getUrl() { return url; }
}
