package com.krikbuzz.integration.cricket;

import com.krikbuzz.common.IdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.UpdateTimestamp;

/** Daily request counter per external provider, used to stay inside free-plan quotas. */
@Entity
@Table(name = "api_usage")
public class ApiUsage extends IdEntity {

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    @Column(name = "request_count", nullable = false)
    private int requestCount;

    @Column(name = "hits_today")
    private Integer hitsToday;

    @Column(name = "hits_limit")
    private Integer hitsLimit;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public ApiUsage() {
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public LocalDate getUsageDate() {
        return usageDate;
    }

    public void setUsageDate(LocalDate usageDate) {
        this.usageDate = usageDate;
    }

    public int getRequestCount() {
        return requestCount;
    }

    public void setRequestCount(int requestCount) {
        this.requestCount = requestCount;
    }

    public Integer getHitsToday() {
        return hitsToday;
    }

    public void setHitsToday(Integer hitsToday) {
        this.hitsToday = hitsToday;
    }

    public Integer getHitsLimit() {
        return hitsLimit;
    }

    public void setHitsLimit(Integer hitsLimit) {
        this.hitsLimit = hitsLimit;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
