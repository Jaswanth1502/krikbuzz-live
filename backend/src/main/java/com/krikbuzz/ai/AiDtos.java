package com.krikbuzz.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AiDtos {

    private AiDtos() {
    }

    public record AskRequest(@NotBlank @Size(max = 500) String question) {
    }
}
