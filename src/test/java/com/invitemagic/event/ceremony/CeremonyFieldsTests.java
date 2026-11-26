package com.invitemagic.event.ceremony;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CeremonyFieldsTests {
    private static CeremonyDtos.Write form(String type, String title, String date, String start, String end,
            String map, String theme, String description) {
        return new CeremonyDtos.Write(0L, null, type, title, date, start, end, " ", null, " Delhi ",
                map, null, description, theme);
    }

    @Test void parsesEveryStableTypeAndPreservesUnicode() {
        for (CeremonyType type : CeremonyType.values()) {
            var fields = CeremonyFields.from(form(type.name(), "  क्ष्‍मा Cafe\u0301 💌　", "2000-02-29",
                    "07:00", "08:45", "https://example.test/a?q=Delhi", "theme_1-A", " पंक्ति 1\r\nपंक्ति 2 "));
            assertEquals(type, fields.type());
            assertEquals("क्ष्‍मा Café 💌", fields.title());
            assertEquals(LocalDate.of(2000, 2, 29), fields.date());
            assertEquals(LocalTime.of(7, 0), fields.start());
            assertEquals(LocalTime.of(8, 45), fields.end());
            assertNull(fields.venue());
            assertEquals("Delhi", fields.city());
            assertEquals("पंक्ति 1\nपंक्ति 2", fields.description());
        }
    }

    @Test void validatesCodePointLimitsAndControls() {
        var max = form("HALDI", "💌".repeat(150), "2026-12-01", null, " ", null, null, "💌".repeat(2000));
        assertEquals("💌".repeat(150), CeremonyFields.from(max).title());
        for (String title : List.of("💌".repeat(151), "　", "line\nnext", "name\u202e", "name\u0001")) {
            bad(form("HALDI", title, "2026-12-01", null, null, null, null, null));
        }
        bad(form("HALDI", "Title", "2026-12-01", null, null, null, null, "💌".repeat(2001)));
        bad(form("haldi", "Title", "2026-12-01", null, null, null, null, null));
        bad(form("HALDI", "Title", "2026-12-01", null, null, null, "../theme", null));
    }

    @Test void rejectsInvalidDatesTimesAndMapLinks() {
        for (String value : List.of("2026-02-29", "2026-2-01", "0999-12-25", "10000-01-01")) {
            bad(form("HALDI", "Title", value, null, null, null, null, null));
        }
        for (String value : List.of("24:00", "23:60", "8:00", "08:00:00")) {
            bad(form("HALDI", "Title", "2026-12-01", value, null, null, null, null));
        }
        bad(form("HALDI", "Title", "2026-12-01", "23:59", "00:30", null, null, null));
        bad(form("HALDI", "Title", "2026-12-01", "18:00", "18:00", null, null, null));
        bad(form("HALDI", "Title", "2026-12-01", null, "03:00", null, null, null));
        for (String value : List.of("http://example.test", "javascript:alert(1)", "data:text/plain,text", "file:///tmp/a",
                "/relative", "https:///missing", "https://user:pass@example.test/", "https://example.test/%0A")) {
            bad(form("HALDI", "Title", "2026-12-01", null, null, value, null, null));
        }
    }

    @Test void checksExactPermutationWithoutMutatingTheInput() {
        var a = mock(WeddingCeremony.class);
        var b = mock(WeddingCeremony.class);
        when(a.id()).thenReturn(1L);
        when(b.id()).thenReturn(2L);
        var current = List.of(a,b);
        assertEquals(List.of(b,a), CeremonyService.permutation(current, List.of(2L,1L)));
        assertEquals(current, CeremonyService.permutation(current, List.of(1L,2L)));
        assertEquals(List.of(), CeremonyService.permutation(List.of(), List.of()));
        for (List<Long> order : List.of(List.of(1L), List.of(1L,1L), List.of(1L,3L), Arrays.asList(1L,null))) {
            assertThrows(ResponseStatusException.class, () -> CeremonyService.permutation(current, order));
        }
    }

    private static void bad(CeremonyDtos.Write request) {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> CeremonyFields.from(request)).getStatusCode());
    }
}
