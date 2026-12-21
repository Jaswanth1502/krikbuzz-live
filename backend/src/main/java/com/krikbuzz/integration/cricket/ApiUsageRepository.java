package com.krikbuzz.integration.cricket;

import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.Optional;

public interface ApiUsageRepository extends JpaRepository<ApiUsage, Long> {

    Optional<ApiUsage> findByProviderAndUsageDate(String provider, LocalDate usageDate);
}
