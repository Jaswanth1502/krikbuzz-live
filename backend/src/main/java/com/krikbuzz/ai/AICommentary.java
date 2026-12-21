package com.krikbuzz.ai;

import com.krikbuzz.common.BaseEntity;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "ai_commentary")
public class AICommentary extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "match_id", nullable = false)
    private Match match;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_event_id")
    private MatchEvent matchEvent;

    @Enumerated(EnumType.STRING)
    @Column(name = "commentary_type", nullable = false, length = 20)
    private CommentaryType commentaryType;

    @Column(name = "content", nullable = false, columnDefinition = "text")
    private String content;

    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @Column(name = "innings_number")
    private Short inningsNumber;

    @Column(name = "event_sequence")
    private Long eventSequence;

    public AICommentary() {
    }

    public Match getMatch() {
        return match;
    }

    public void setMatch(Match match) {
        this.match = match;
    }

    public MatchEvent getMatchEvent() {
        return matchEvent;
    }

    public void setMatchEvent(MatchEvent matchEvent) {
        this.matchEvent = matchEvent;
    }

    public CommentaryType getCommentaryType() {
        return commentaryType;
    }

    public void setCommentaryType(CommentaryType commentaryType) {
        this.commentaryType = commentaryType;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public Short getInningsNumber() {
        return inningsNumber;
    }

    public void setInningsNumber(Short inningsNumber) {
        this.inningsNumber = inningsNumber;
    }

    public Long getEventSequence() {
        return eventSequence;
    }

    public void setEventSequence(Long eventSequence) {
        this.eventSequence = eventSequence;
    }
}
