package com.krikbuzz.chat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic first line of moderation: links, character floods, shouting and a configurable blocklist
 * (KRIKBUZZ_CHAT_BLOCKED_WORDS, comma separated). Blocked words flag the message for review instead of
 * silently deleting it.
 */
@Component
@org.springframework.core.annotation.Order(0)
public class RuleBasedChatModerator implements ChatModerator {

    private static final Pattern LINK = Pattern.compile("(?i)(https?://|www\\.|\\b[a-z0-9-]+\\.(com|net|org|io|xyz|ru|in)\\b)");
    private static final Pattern FLOOD = Pattern.compile("(.)\\1{9,}");

    private final List<String> blocked;

    public RuleBasedChatModerator(@Value("${krikbuzz.chat.blocked-words:}") List<String> blocked) {
        this.blocked = blocked.stream().map(w -> w.trim().toLowerCase(Locale.ROOT)).filter(w -> !w.isEmpty()).toList();
    }

    @Override
    public Verdict review(String content) {
        if (LINK.matcher(content).find()) return Verdict.reject("Links are not allowed in match chat");
        if (FLOOD.matcher(content).find()) return Verdict.reject("Please don't flood the chat");
        long letters = content.chars().filter(Character::isLetter).count();
        long upper = content.chars().filter(Character::isUpperCase).count();
        if (letters >= 12 && upper * 100 / letters > 80) return Verdict.reject("Please don't shout (too many capitals)");
        String folded = Normalizer.normalize(content, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", "");
        for (String w : blocked) {
            if ((" " + folded + " ").contains(" " + w + " ")) return Verdict.flag("Contains a blocked word");
        }
        return Verdict.ALLOW;
    }
}
