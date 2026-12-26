package com.krikbuzz.video;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Broadcasters a "Watch live on ..." button may open. A fixed list, so a pirate site can never be linked by mistake;
 * add a line here when another official broadcaster is needed.
 */
public enum OfficialService {
    JIOHOTSTAR("JioHotstar", "hotstar.com", "jiohotstar.com"),
    FANCODE("FanCode", "fancode.com"),
    SONY_LIV("Sony LIV", "sonyliv.com"),
    PRIME_VIDEO("Prime Video", "primevideo.com");

    /** A checked link: the broadcaster's display name and an https URL on its own domain. */
    public record Link(String name, String url) {
    }

    private final String displayName;
    private final String[] domains;

    OfficialService(String displayName, String... domains) {
        this.displayName = displayName;
        this.domains = domains;
    }

    public static Link parse(String raw) {
        URI uri;
        try {
            uri = new URI(raw == null ? "" : raw.trim());
        } catch (URISyntaxException e) {
            throw new InvalidStreamLinkException("That is not a valid link.");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host.isEmpty() || uri.getUserInfo() != null) {
            throw new InvalidStreamLinkException("Paste the full https link of the match or series.");
        }
        for (OfficialService s : values()) {
            for (String domain : s.domains) {
                if (host.equals(domain) || host.endsWith("." + domain)) return new Link(s.displayName, uri.toString());
            }
        }
        throw new InvalidStreamLinkException("Only links to official broadcasters are allowed: "
                + Arrays.stream(values()).map(s -> s.displayName).collect(Collectors.joining(", ")) + ".");
    }
}
