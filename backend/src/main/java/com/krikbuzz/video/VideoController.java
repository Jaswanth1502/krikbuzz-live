package com.krikbuzz.video;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.MatchRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VideoController {

    private final VideoProvider provider;
    private final MatchRepository matches;

    public VideoController(VideoProvider provider, MatchRepository matches) {
        this.provider = provider;
        this.matches = matches;
    }

    public record VideoView(boolean available, String provider, String message, VideoProvider.VideoStream stream) {
    }

    @GetMapping("/api/v1/matches/{matchId}/video")
    public VideoView video(@PathVariable long matchId) {
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
        return provider.streamFor(matchId)
                .map(s -> new VideoView(true, provider.name(), null, s))
                .orElseGet(() -> new VideoView(false, provider.name(),
                        "Video is not available: no licensed video provider is configured.", null));
    }
}
