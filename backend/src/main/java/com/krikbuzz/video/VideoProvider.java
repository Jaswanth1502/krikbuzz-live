package com.krikbuzz.video;

import java.util.Optional;

/**
 * Source of licensed match video. Krikbuzz embeds nothing unless an authorised provider is configured; the
 * only implementation today is {@link NoVideoProvider}.
 */
public interface VideoProvider {

    String name();

    /** A licensed stream or highlight for the match, if this provider has the rights to one. */
    Optional<VideoStream> streamFor(long matchId);

    record VideoStream(String embedUrl, String kind, String attribution) {
    }
}
