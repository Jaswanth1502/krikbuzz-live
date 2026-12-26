package com.krikbuzz.video;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/** The licensed stream an admin attached to a match. */
@Entity
@Table(name = "match_video_streams")
public class MatchVideoStream {

    public enum Kind { YOUTUBE, HLS }

    @Id
    @Column(name = "match_id")
    private Long matchId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Kind kind;

    @Column(name = "source_url", nullable = false)
    private String sourceUrl;

    @Column(name = "embed_url", nullable = false)
    private String embedUrl;

    @Column(nullable = false, length = 200)
    private String attribution;

    @Column(name = "rights_confirmed_by", nullable = false)
    private Long rightsConfirmedBy;

    @Column(name = "rights_confirmed_at", nullable = false)
    private Instant rightsConfirmedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MatchVideoStream() {
    }

    public MatchVideoStream(Long matchId) {
        this.matchId = matchId;
    }

    public void update(StreamLink link, String attribution, long confirmedBy, Instant confirmedAt) {
        this.kind = link.kind();
        this.sourceUrl = link.sourceUrl();
        this.embedUrl = link.embedUrl();
        this.attribution = attribution;
        this.rightsConfirmedBy = confirmedBy;
        this.rightsConfirmedAt = confirmedAt;
    }

    public Long getMatchId() { return matchId; }
    public Kind getKind() { return kind; }
    public String getSourceUrl() { return sourceUrl; }
    /** YouTube's own preview picture; HLS streams have none. */
    public String thumbnailUrl() {
        return kind == Kind.YOUTUBE
                ? "https://i.ytimg.com/vi/" + embedUrl.substring(embedUrl.lastIndexOf('/') + 1) + "/hqdefault.jpg" : null;
    }

    public String getEmbedUrl() { return embedUrl; }
    public String getAttribution() { return attribution; }
    public Long getRightsConfirmedBy() { return rightsConfirmedBy; }
    public Instant getRightsConfirmedAt() { return rightsConfirmedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
