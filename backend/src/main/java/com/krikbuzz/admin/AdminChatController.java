package com.krikbuzz.admin;

import com.krikbuzz.chat.ChatDtos.ChatMessageView;
import com.krikbuzz.chat.ChatMessageStatus;
import com.krikbuzz.chat.ChatService;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/chat")
public class AdminChatController {

    private final ChatService chat;

    public AdminChatController(ChatService chat) {
        this.chat = chat;
    }

    public record ModerationRequest(@Size(max = 200) String reason) {
    }

    @GetMapping("/flagged")
    public List<ChatMessageView> flagged(@RequestParam(defaultValue = "50") int limit) {
        return chat.flagged(Math.min(Math.max(limit, 1), 200));
    }

    @PostMapping("/messages/{id}/hide")
    public ChatMessageView hide(@PathVariable long id, @RequestBody(required = false) ModerationRequest req) {
        return chat.setStatus(id, ChatMessageStatus.HIDDEN, req == null ? "Hidden by moderator" : req.reason());
    }

    @PostMapping("/messages/{id}/approve")
    public ChatMessageView approve(@PathVariable long id) {
        return chat.setStatus(id, ChatMessageStatus.VISIBLE, null);
    }
}
