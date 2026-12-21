package com.krikbuzz.integration.cricket;

import java.util.List;
import java.util.Optional;

/** Adapter for a real-match data provider. Implementations must normalize into {@link ProviderMatch}. */
public interface CricketProvider {

    String name();

    boolean isAvailable();

    List<ProviderMatch> currentMatches(RequestPriority priority);

    Optional<ProviderMatch> match(String externalId, RequestPriority priority);

    /** AUTOMATIC calls (polling) stop earlier than MANUAL admin calls so the daily quota keeps a reserve. */
    enum RequestPriority { AUTOMATIC, MANUAL }
}
