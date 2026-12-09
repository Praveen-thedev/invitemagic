package com.invitemagic.invitation.generation;

import com.invitemagic.event.WeddingEvent;
import com.invitemagic.invitation.dto.CreateInvitationRequest;
import com.invitemagic.rendering.CardLanguage;
import com.invitemagic.personalization.Personalization;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Canonical meaningful payload; legacy claimed customer fields never affect ownership or identity. */
public record GenerationRequest(String bride, String groom, LocalDate date, String venue, String city, String code,
        CardLanguage language,Personalization.Design design) {
    public static GenerationRequest of(CreateInvitationRequest r) {
        return of(r,null);
    }
    public static GenerationRequest of(CreateInvitationRequest r,Personalization.Design design) {
        return new GenerationRequest(normalize(r.brideName()), normalize(r.groomName()), r.weddingDate(),
                normalize(r.venue()), normalize(r.city()), normalize(r.templateCode()), CardLanguage.from(r.language()),design);
    }
    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : Normalizer.normalize(value.strip(), Normalizer.Form.NFC);
    }
    public WeddingEvent renderEvent() { return new WeddingEvent(null, bride, groom, date, venue, city); }
    public String fingerprint() {
        try (var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes)) {
            for (String s : Arrays.asList(bride, groom, date.toString(), venue, city, code)) {
                byte[] text = s == null ? null : s.getBytes(StandardCharsets.UTF_8);
                out.writeInt(text == null ? -1 : text.length);
                if (text != null) out.write(text);
            }
            // The original encoding identifies English, including operations saved before V003.
            if (language != CardLanguage.EN) out.writeUTF(language.code());
            if (design!=null) out.writeUTF("personalization-v1:"+Personalization.fingerprint(design));
            return hash(HexFormat.of().formatHex(bytes.toByteArray()));
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
    public static String studioKey(UUID draftId) {
        return UUID.nameUUIDFromBytes(("studio:card:v1:" + draftId).getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static String keyHash(String key, boolean required) {
        if (key == null) {
            if (required) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key is required");
            key = UUID.randomUUID().toString(); // legacy: new logical operation on every request
        }
        try {
            if (key.length() != 36 || !UUID.fromString(key).toString().equalsIgnoreCase(key)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID");
        }
        return hash(key.toLowerCase(Locale.ROOT));
    }
    private static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
