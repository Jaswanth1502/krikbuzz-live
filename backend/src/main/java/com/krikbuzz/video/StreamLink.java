package com.krikbuzz.video;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A validated stream link. Only two shapes are accepted:
 * <ul>
 *   <li>YouTube video or live links (youtube.com/watch?v=ID, /live/ID, /embed/ID, youtu.be/ID). They are played
 *       through YouTube's privacy-enhanced embed, so YouTube's own player, rights checks and ads apply.</li>
 *   <li>HLS playlists ({@code https://…/….m3u8}) from a rights holder or your own streaming service.</li>
 * </ul>
 * Anything else is refused: Krikbuzz never scrapes or re-hosts other sites' video.
 */
public record StreamLink(MatchVideoStream.Kind kind, String sourceUrl, String embedUrl) {

    private static final Pattern YT_ID = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Set<String> YT_HOSTS = Set.of("youtube.com", "www.youtube.com", "m.youtube.com");
    static final String YT_EMBED = "https://www.youtube-nocookie.com/embed/";

    public static StreamLink parse(String raw, boolean allowLocalHttp) {
        if (raw == null || raw.isBlank()) throw new InvalidStreamLinkException("Paste a stream link.");
        URI uri;
        try {
            uri = new URI(raw.trim());
        } catch (URISyntaxException e) {
            throw new InvalidStreamLinkException("That is not a valid link.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (uri.getUserInfo() != null) throw new InvalidStreamLinkException("Links with a user name or password are not allowed.");

        String ytId = null;
        if (YT_HOSTS.contains(host)) {
            if (path.equals("/watch")) ytId = queryParam(uri.getRawQuery(), "v");
            else if (path.startsWith("/live/") || path.startsWith("/embed/")) ytId = path.substring(path.indexOf('/', 1) + 1);
        } else if (host.equals("youtu.be")) {
            ytId = path.length() > 1 ? path.substring(1) : null;
        }
        if (YT_HOSTS.contains(host) || host.equals("youtu.be")) {
            if (ytId != null && ytId.endsWith("/")) ytId = ytId.substring(0, ytId.length() - 1);
            if (ytId == null || !YT_ID.matcher(ytId).matches()) {
                throw new InvalidStreamLinkException("Use a YouTube video or live link, e.g. https://www.youtube.com/live/<id>.");
            }
            return new StreamLink(MatchVideoStream.Kind.YOUTUBE, "https://www.youtube.com/watch?v=" + ytId, YT_EMBED + ytId);
        }

        boolean local = host.equals("localhost") || host.equals("127.0.0.1");
        boolean schemeOk = scheme.equals("https") || (allowLocalHttp && local && scheme.equals("http"));
        if (!schemeOk) throw new InvalidStreamLinkException("Stream links must use https.");
        if (!path.toLowerCase(Locale.ROOT).endsWith(".m3u8")) {
            throw new InvalidStreamLinkException("Use a YouTube link or an HLS playlist link ending in .m3u8.");
        }
        String url = uri.toString();
        return new StreamLink(MatchVideoStream.Kind.HLS, url, url);
    }

    private static String queryParam(String rawQuery, String name) {
        if (rawQuery == null) return null;
        for (String part : rawQuery.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(name)) return part.substring(eq + 1);
        }
        return null;
    }
}
