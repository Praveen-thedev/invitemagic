package com.invitemagic.event.ceremony;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class CeremonyDtos {
    private CeremonyDtos() {}

    public record Write(@NotNull @PositiveOrZero Long scheduleVersion, @PositiveOrZero Long version,
            String ceremonyType, String title, String ceremonyDate, String startTime, String endTime,
            String venueName, String venueAddress, String city, String mapUrl, String dressCode,
            String description, String themeCode) {}

    public record Reorder(@NotNull @PositiveOrZero Long scheduleVersion,
            @NotNull @Size(max = CeremonyService.LIMIT) List<@NotNull @Positive Long> ceremonyIds) {}

    public record Primary(LocalDate date, String venue, String city) {}

    public record Item(Long id, String ceremonyType, String title, LocalDate ceremonyDate, String startTime,
            String endTime, String venueName, String venueAddress, String city, String mapUrl, String dressCode,
            String description, String themeCode, int displayOrder, Instant createdAt, Instant updatedAt, long version) {}

    public record Schedule(long scheduleVersion, Primary primary, List<Item> ceremonies) {
        public Schedule { ceremonies = List.copyOf(ceremonies); }
    }
}
