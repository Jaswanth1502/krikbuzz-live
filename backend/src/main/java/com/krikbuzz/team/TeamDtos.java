package com.krikbuzz.team;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class TeamDtos {

    private TeamDtos() {
    }

    public record TeamRequest(
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Size(min = 2, max = 10) @Pattern(regexp = "^[A-Za-z0-9]+$", message = "letters and digits only")
            String shortName,
            @Size(max = 100) String country,
            @Size(max = 500) @Pattern(regexp = "^(https://.*)?$", message = "must be an https URL") String logoUrl) {
    }

    public record TeamResponse(Long id, String name, String shortName, String country, String logoUrl) {
        public static TeamResponse from(Team t) {
            return new TeamResponse(t.getId(), t.getName(), t.getShortName(), t.getCountry(), t.getLogoUrl());
        }
    }
}
