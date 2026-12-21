package com.krikbuzz.video;

import org.springframework.stereotype.Component;

import java.util.Optional;

/** Placeholder until a licensed provider and credentials exist. Never returns a stream. */
@Component
public class NoVideoProvider implements VideoProvider {

    @Override
    public String name() {
        return "none";
    }

    @Override
    public Optional<VideoStream> streamFor(long matchId) {
        return Optional.empty();
    }
}
