package com.krikbuzz.tournament;

import com.krikbuzz.match.MatchFormat;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public final class TournamentDtos {

    private TournamentDtos() {
    }

    public record TournamentRequest(@NotBlank @Size(max = 200) String name, @NotNull MatchFormat format,
                                    LocalDate startDate, LocalDate endDate) {
        @AssertTrue(message = "endDate must not be before startDate")
        public boolean isDateRangeValid() {
            return startDate == null || endDate == null || !endDate.isBefore(startDate);
        }
    }

    public record TournamentResponse(Long id, String name, MatchFormat format, LocalDate startDate, LocalDate endDate) {
        public static TournamentResponse from(Tournament t) {
            return new TournamentResponse(t.getId(), t.getName(), t.getFormat(), t.getStartDate(), t.getEndDate());
        }
    }
}
