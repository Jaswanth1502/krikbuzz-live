package com.krikbuzz.integration.cricket;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;

public interface ApiUsageRepository extends JpaRepository<ApiUsage, Long> {

    Optional<ApiUsage> findByProviderAndUsageDate(String provider, LocalDate usageDate);

    /**
     * Atomically reserves {@code cost} hits for the day if {@code request_count + cost <= limit}.
     * Returns the new count, or null when the budget cannot cover the cost. Safe across threads and instances.
     */
    @Query(nativeQuery = true, value = """
            INSERT INTO api_usage (provider, usage_date, request_count, updated_at)
            VALUES (:provider, :day, :cost, now())
            ON CONFLICT (provider, usage_date) DO UPDATE
                SET request_count = api_usage.request_count + :cost, updated_at = now()
                WHERE api_usage.request_count + :cost <= :limit
            RETURNING request_count
            """)
    Integer tryReserveCost(String provider, LocalDate day, int cost, int limit);

    default Integer tryReserve(String provider, LocalDate day, int limit) {
        return tryReserveCost(provider, day, 1, limit);
    }
}
