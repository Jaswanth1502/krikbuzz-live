package com.krikbuzz.video;

import com.krikbuzz.auth.CurrentUser;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.MatchRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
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

@RestController
public class VideoController {

    private final VideoProvider provider;
    private final MatchRepository matches;
    private final MatchVideoStreamRepository streams;
    private final boolean allowLocalHttp;

    public VideoController(VideoProvider provider, MatchRepository matches, MatchVideoStreamRepository streams,
                           @Value("${krikbuzz.video.allow-local-http:false}") boolean allowLocalHttp) {
        this.provider = provider;
        this.matches = matches;
        this.streams = streams;
        this.allowLocalHttp = allowLocalHttp;
    }

    public record VideoView(boolean available, String provider, String message, VideoProvider.VideoStream stream) {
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
        requireMatch(matchId);
        return provider.streamFor(matchId)
                .map(s -> new VideoView(true, provider.name(), null, s))
                .orElseGet(() -> new VideoView(false, provider.name(),
                        "No live video for this match. Video plays only from a stream we are licensed to show.", null));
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

    private void requireMatch(long matchId) {
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
    }
}
