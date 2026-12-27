package com.krikbuzz.player;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public final class PlayerDtos {

    private PlayerDtos() {
    }

    public record PlayerRequest(
            @NotBlank @Size(max = 150) String fullName,
            Long teamId,
            PlayerRole role,
            @Size(max = 50) String battingStyle,
            @Size(max = 80) String bowlingStyle,
            @Size(max = 100) String country,
            @Past LocalDate dateOfBirth) {
    }

    public record PlayerResponse(Long id, String fullName, Long teamId, String teamShortName, PlayerRole role,
                                 String battingStyle, String bowlingStyle, String country, LocalDate dateOfBirth,
                                 String gender, String latestTeam, int careerMatches, String cricinfoId) {
        public static PlayerResponse from(Player p) {
            return new PlayerResponse(p.getId(), p.getFullName(),
                    p.getTeam() == null ? null : p.getTeam().getId(),
                    p.getTeam() == null ? null : p.getTeam().getShortName(),
                    p.getRole(), p.getBattingStyle(), p.getBowlingStyle(), p.getCountry(), p.getDateOfBirth(),
                    p.getGender(), p.getLatestTeam(), p.getCareerMatches(), p.getCricinfoId());
        }
    }
}
