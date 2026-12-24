package com.krikbuzz.video;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StreamLinkTest {

    @Test
    void acceptsTheYouTubeLinkShapesAndUsesThePrivacyEnhancedEmbed() {
        for (String url : new String[]{
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10",
                "https://youtube.com/live/dQw4w9WgXcQ",
                "https://m.youtube.com/watch?feature=share&v=dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ",
                "https://www.youtube.com/embed/dQw4w9WgXcQ"}) {
            StreamLink l = StreamLink.parse(url, false);
            assertThat(l.kind()).isEqualTo(MatchVideoStream.Kind.YOUTUBE);
            assertThat(l.embedUrl()).isEqualTo("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ");
            assertThat(l.sourceUrl()).isEqualTo("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        }
    }

    @Test
    void acceptsHttpsHlsPlaylists() {
        StreamLink l = StreamLink.parse("https://cdn.example.com/live/match42/index.m3u8?token=abc", false);
        assertThat(l.kind()).isEqualTo(MatchVideoStream.Kind.HLS);
        assertThat(l.embedUrl()).isEqualTo("https://cdn.example.com/live/match42/index.m3u8?token=abc");
    }

    @Test
    void refusesEverythingElse() {
        for (String bad : new String[]{"", "not a url", "http://cdn.example.com/a.m3u8", "https://example.com/watch.html",
                "https://www.youtube.com/watch?v=short", "https://www.youtube.com/channel/abc", "javascript:alert(1)",
                "https://user:pass@cdn.example.com/a.m3u8", "ftp://cdn.example.com/a.m3u8",
                "https://evil.example/youtube.com/watch?v=dQw4w9WgXcQ"}) {
            assertThatThrownBy(() -> StreamLink.parse(bad, false)).as(bad).isInstanceOf(InvalidStreamLinkException.class);
        }
    }

    @Test
    void localHttpOnlyWhenExplicitlyAllowed() {
        assertThatThrownBy(() -> StreamLink.parse("http://localhost:5173/dev/stream.m3u8", false))
                .isInstanceOf(InvalidStreamLinkException.class);
        assertThat(StreamLink.parse("http://localhost:5173/dev/stream.m3u8", true).kind()).isEqualTo(MatchVideoStream.Kind.HLS);
        assertThatThrownBy(() -> StreamLink.parse("http://cdn.example.com/a.m3u8", true))
                .isInstanceOf(InvalidStreamLinkException.class);
    }
}
