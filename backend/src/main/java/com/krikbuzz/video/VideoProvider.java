package com.krikbuzz.video;

import java.util.Optional;

/**
 * Source of licensed match video. Krikbuzz plays nothing unless a stream the operator is allowed to show has been
 * attached (see {@link StoredVideoProvider}).
 */
public interface VideoProvider {
    String name();

    /** A licensed stream for the match, if one has been attached. */
    Optional<VideoStream> streamFor(long matchId);

    /** {@code kind} is YOUTUBE (embed URL for an iframe) or HLS (playlist URL for a video element). */
    record VideoStream(String embedUrl, String kind, String attribution) {
    }
}
