package com.krikbuzz.video;

import com.krikbuzz.auth.CurrentUser;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchDtos.MatchResponse;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;

@RestController
public class VideoController {

    private static final Set<MatchStatus> IN_PLAY = Set.of(MatchStatus.LIVE, MatchStatus.PAUSED, MatchStatus.INNINGS_BREAK);
    private static final int MAX_STREAM_CARDS = 12;

    private final VideoProvider provider;
    private final MatchRepository matches;
    private final MatchVideoStreamRepository streams;
    private final OfficialWatchLinkRepository watchLinks;
    private final MatchService matchService;
    private final boolean allowLocalHttp;

    public VideoController(VideoProvider provider, MatchRepository matches, MatchVideoStreamRepository streams,
                           OfficialWatchLinkRepository watchLinks, MatchService matchService,
                           @Value("${krikbuzz.video.allow-local-http:false}") boolean allowLocalHttp) {
        this.provider = provider;
        this.matches = matches;
        this.streams = streams;
        this.watchLinks = watchLinks;
        this.matchService = matchService;
        this.allowLocalHttp = allowLocalHttp;
    }

    public record VideoView(boolean available, String provider, String message, VideoProvider.VideoStream stream,
                            OfficialService.Link officialLink) {
    }

    /** A live match whose stream plays inside the app. */
    public record StreamCard(MatchResponse match, String attribution, String thumbnailUrl) {
    }

    public record WatchLinkRequest(@NotBlank @Size(max = 2000) String url) {
    }

    /** Admin input: the link, who it comes from, and an explicit confirmation of the right to show it. */
    public record StreamRequest(@NotBlank @Size(max = 2000) String url,
                                @NotBlank @Size(max = 200) String attribution,
                                @AssertTrue(message = "confirm that you have the right to show this stream") boolean rightsConfirmed) {
    }

    public record AdminStreamView(long matchId, String kind, String sourceUrl, String embedUrl, String attribution,
                                  long rightsConfirmedBy, Instant rightsConfirmedAt) {
        static AdminStreamView of(MatchVideoStream s) {
            return new AdminStreamView(s.getMatchId(), s.getKind().name(), s.getSourceUrl(), s.getEmbedUrl(),
                    s.getAttribution(), s.getRightsConfirmedBy(), s.getRightsConfirmedAt());
        }
    }

    @GetMapping("/api/v1/matches/{matchId}/video")
    public VideoView video(@PathVariable long matchId) {
        OfficialService.Link official = officialLink(findMatch(matchId));
        return provider.streamFor(matchId)
                .map(s -> new VideoView(true, provider.name(), null, s, official))
                .orElseGet(() -> new VideoView(false, provider.name(),
                        "No live video for this match. Video plays only from a stream we are licensed to show.", null, official));
    }

    /** Live matches with a stream attached, for the "Free live streams" section on the home page. */
    @GetMapping("/api/v1/matches/streams")
    public List<StreamCard> liveStreams() {
        return streams.findByMatchStatusIn(IN_PLAY, PageRequest.of(0, MAX_STREAM_CARDS)).stream()
                .map(s -> new StreamCard(matchService.get(s.getMatchId()), s.getAttribution(), s.thumbnailUrl()))
                .toList();
    }

    /** Saves the official broadcaster page for the match's whole series. */
    @PutMapping("/api/v1/admin/matches/{matchId}/watch-link")
    @Transactional
    public OfficialService.Link saveWatchLink(@PathVariable long matchId, @Valid @RequestBody WatchLinkRequest req) {
        long seriesId = requireSeries(matchId);
        OfficialService.Link link = OfficialService.parse(req.url());
        OfficialWatchLink row = watchLinks.findById(seriesId).orElseGet(() -> new OfficialWatchLink(seriesId));
        row.update(link);
        watchLinks.save(row);
        return link;
    }

    @DeleteMapping("/api/v1/admin/matches/{matchId}/watch-link")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void removeWatchLink(@PathVariable long matchId) {
        watchLinks.deleteById(requireSeries(matchId));
    }

    @PutMapping("/api/v1/admin/matches/{matchId}/video")
    @Transactional
    public AdminStreamView attach(@PathVariable long matchId, @Valid @RequestBody StreamRequest req,
                                  @AuthenticationPrincipal Jwt jwt) {
        requireMatch(matchId);
        StreamLink link = StreamLink.parse(req.url(), allowLocalHttp);
        MatchVideoStream s = streams.findById(matchId).orElseGet(() -> new MatchVideoStream(matchId));
        s.update(link, req.attribution().strip(), CurrentUser.id(jwt), Instant.now(Clock.systemUTC()));
        return AdminStreamView.of(streams.save(s));
    }

    @DeleteMapping("/api/v1/admin/matches/{matchId}/video")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void detach(@PathVariable long matchId) {
        requireMatch(matchId);
        streams.deleteById(matchId);
    }

    @ExceptionHandler(InvalidStreamLinkException.class)
    ProblemDetail invalidLink(InvalidStreamLinkException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        pd.setTitle("Bad Request");
        return pd;
    }

    private Match findMatch(long matchId) {
        return matches.findWithTeamsById(matchId).orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
    }

    private OfficialService.Link officialLink(Match match) {
        if (match.getTournament() == null) return null;
        return watchLinks.findById(match.getTournament().getId())
                .map(l -> new OfficialService.Link(l.getName(), l.getUrl())).orElse(null);
    }

    private long requireSeries(long matchId) {
        Match match = findMatch(matchId);
        if (match.getTournament() == null) {
            throw new InvalidStreamLinkException("This match has no series, so an official link cannot be saved for it.");
        }
        return match.getTournament().getId();
    }

    private void requireMatch(long matchId) {
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
    }
}
