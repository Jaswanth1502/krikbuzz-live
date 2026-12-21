package com.krikbuzz.chat;

/**
 * Decides whether a chat message may be shown. Rule-based by default; Stage 11 adds an AI-assisted
 * implementation that is consulted only after these rules pass.
 */
public interface ChatModerator {

    Verdict review(String content);

    record Verdict(Decision decision, String reason) {
        public static final Verdict ALLOW = new Verdict(Decision.ALLOW, null);

        public static Verdict reject(String reason) {
            return new Verdict(Decision.REJECT, reason);
        }

        public static Verdict flag(String reason) {
            return new Verdict(Decision.FLAG, reason);
        }
    }

    /** REJECT: not stored, sender told why. FLAG: stored hidden for an admin to review. */
    enum Decision { ALLOW, FLAG, REJECT }
}
