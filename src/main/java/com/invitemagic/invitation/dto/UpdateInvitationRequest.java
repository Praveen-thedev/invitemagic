package com.invitemagic.invitation.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.Objects;

/** Null internally means omitted. JSON setters reject explicit nulls. */
public class UpdateInvitationRequest {
    @Size(max = 150) @Pattern(regexp = "(?s).*\\S.*")
    private String brideName;
    @Size(max = 150) @Pattern(regexp = "(?s).*\\S.*")
    private String groomName;
    @FutureOrPresent
    @JsonFormat(pattern = "uuuu-MM-dd", lenient = OptBoolean.FALSE)
    private LocalDate weddingDate;
    @Size(max = 300) @Pattern(regexp = "(?s).*\\S.*")
    private String venue;
    @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*")
    private String city;
    @Size(max = 100) @Pattern(regexp = "[A-Z][A-Z0-9_]*")
    private String templateCode;

    public String getBrideName() { return brideName; }
    public String getGroomName() { return groomName; }
    public LocalDate getWeddingDate() { return weddingDate; }
    public String getVenue() { return venue; }
    public String getCity() { return city; }
    public String getTemplateCode() { return templateCode; }

    public void setBrideName(String value) { brideName = Objects.requireNonNull(value, "brideName cannot be null"); }
    public void setGroomName(String value) { groomName = Objects.requireNonNull(value, "groomName cannot be null"); }
    public void setWeddingDate(LocalDate value) { weddingDate = Objects.requireNonNull(value, "weddingDate cannot be null"); }
    public void setVenue(String value) { venue = Objects.requireNonNull(value, "venue cannot be null"); }
    public void setCity(String value) { city = Objects.requireNonNull(value, "city cannot be null"); }
    public void setTemplateCode(String value) { templateCode = Objects.requireNonNull(value, "templateCode cannot be null"); }

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unsupported invitation field: " + name);
    }

    public boolean isEmpty() {
        return brideName == null && groomName == null && weddingDate == null
                && venue == null && city == null && templateCode == null;
    }
}
