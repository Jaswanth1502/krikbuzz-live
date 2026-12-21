package com.krikbuzz.chat;

import com.krikbuzz.auth.CurrentUser;
import com.krikbuzz.chat.ChatDtos.ChatMessageView;
import com.krikbuzz.chat.ChatDtos.ChatRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

/** Fan chat over REST and STOMP ({@code SEND /app/matches/{id}/chat}). */
@RestController
@Validated
public class ChatController {

    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/api/v1/matches/{matchId}/chat")
    public List<ChatMessageView> history(@PathVariable long matchId, @RequestParam(required = false) Long before,
                                         @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return chat.history(matchId, before, limit);
    }

    @PostMapping("/api/v1/matches/{matchId}/chat")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageView post(@PathVariable long matchId, @Valid @RequestBody ChatRequest req,
                                @AuthenticationPrincipal Jwt jwt) {
        return chat.post(CurrentUser.id(jwt), matchId, req.content());
    }

    @MessageMapping("/matches/{matchId}/chat")
    public void stompPost(@DestinationVariable long matchId, @Payload ChatRequest req, Principal principal) {
        if (!(principal instanceof JwtAuthenticationToken token)) {
            throw new ChatRejectedException("Log in to chat", false);
        }
        chat.post(CurrentUser.id(token.getToken()), matchId, req.content());
    }

    /** STOMP errors go back to the sender only, on /user/queue/errors. */
    @MessageExceptionHandler
    @SendToUser("/queue/errors")
    public Map<String, String> stompError(RuntimeException e) {
        String msg = e instanceof ChatRejectedException ? e.getMessage() : "Message could not be sent";
        return Map.of("error", msg);
    }

    @ExceptionHandler(ChatRejectedException.class)
    ProblemDetail rejected(ChatRejectedException e) {
        HttpStatus s = e.isRateLimited() ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.BAD_REQUEST;
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(s, e.getMessage());
        pd.setTitle(s.getReasonPhrase());
        return pd;
    }
}
