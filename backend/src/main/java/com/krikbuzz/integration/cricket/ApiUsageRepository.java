package com.krikbuzz.integration.cricket;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;

public interface ApiUsageRepository extends JpaRepository<ApiUsage, Long> {

    Optional<ApiUsage> findByProviderAndUsageDate(String provider, LocalDate usageDate);

    /**
     * Atomically reserves one request for the day if the count is below {@code limit}.
     * Returns the new count, or null when the budget is exhausted. Safe across threads and instances.
     */
    @Query(nativeQuery = true, value = """
            INSERT INTO api_usage (provider, usage_date, request_count, updated_at)
            VALUES (:provider, :day, 1, now())
            ON CONFLICT (provider, usage_date) DO UPDATE
                SET request_count = api_usage.request_count + 1, updated_at = now()
                WHERE api_usage.request_count < :limit
            RETURNING request_count
            """)
    Integer tryReserve(String provider, LocalDate day, int limit);
}
