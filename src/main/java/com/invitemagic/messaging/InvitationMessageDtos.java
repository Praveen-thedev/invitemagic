package com.invitemagic.messaging;

import jakarta.validation.constraints.PositiveOrZero;
import java.time.Instant;
import java.util.List;

public final class InvitationMessageDtos {
    private InvitationMessageDtos() {}

    public record PreviewRequest(String language, String tone, Boolean includeEmojis, String hashtag, String story) {}
    public record Preview(String caption, List<String> hashtagSuggestions, String language, String tone, String hashtag) {}
    public record SuggestionRequest(String language) {}
    public record Suggestions(List<String> hashtagSuggestions) {}
    public record SaveRequest(String tone, String caption, String hashtag, @PositiveOrZero Long version) {}
    public record Saved(Long id, String language, String tone, String caption, String hashtag, String shareText,
                        Instant createdAt, Instant updatedAt, long version) {}
}
