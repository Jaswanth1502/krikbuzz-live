package com.krikbuzz.video;

import org.springframework.stereotype.Component;

import java.util.Optional;

/** Streams attached by an admin who confirmed the right to show them. */
@Component
public class StoredVideoProvider implements VideoProvider {

    private final MatchVideoStreamRepository streams;

    public StoredVideoProvider(MatchVideoStreamRepository streams) {
        this.streams = streams;
    }

    @Override
    public String name() {
        return "licensed-link";
    }

    @Override
    public Optional<VideoStream> streamFor(long matchId) {
        return streams.findById(matchId).map(s -> new VideoStream(s.getEmbedUrl(), s.getKind().name(), s.getAttribution()));
    }
}
