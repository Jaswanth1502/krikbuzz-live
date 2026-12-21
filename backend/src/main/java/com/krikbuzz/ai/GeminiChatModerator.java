package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.chat.ChatModerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * AI-assisted moderation, consulted only after the rule-based checks pass. It can only FLAG a message for an
 * admin to review (never reject outright), and it fails open: if Gemini is off or errors, the message is allowed.
 */
@Component
@Order(100)
public class GeminiChatModerator implements ChatModerator {

    private static final Logger log = LoggerFactory.getLogger(GeminiChatModerator.class);

    private final GeminiProperties props;
    private final GeminiClient gemini;
    private final ObjectMapper mapper;

    public GeminiChatModerator(GeminiProperties props, GeminiClient gemini, ObjectMapper mapper) {
        this.props = props;
        this.gemini = gemini;
        this.mapper = mapper;
    }

    @Override
    public Verdict review(String content) {
        if (!props.moderationEnabled() || !props.isConfigured()) return Verdict.ALLOW;
        try {
            GeminiClient.Result r = gemini.generate(Prompts.MODERATION, "MESSAGE:\n" + content, 80, true);
            return interpret(r.text());
        } catch (Exception e) {
            log.warn("AI moderation unavailable, allowing message: {}", e.getMessage());
            return Verdict.ALLOW;
        }
    }

    Verdict interpret(String json) {
        try {
            JsonNode n = mapper.readTree(json);
            if ("FLAG".equalsIgnoreCase(n.path("decision").asText())) {
                String reason = n.path("reason").asText("");
                return Verdict.flag("AI review: " + (reason.isBlank() ? "possible policy issue" : truncate(reason)));
            }
        } catch (Exception e) {
            log.warn("Unparseable AI moderation verdict; allowing");
        }
        return Verdict.ALLOW;
    }

    private static String truncate(String s) {
        return s.length() > 150 ? s.substring(0, 150) : s;
    }
}
