package com.invitemagic.cinematic;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.event.ceremony.CeremonyService;
import com.invitemagic.event.ceremony.CeremonyType;
import com.invitemagic.invitation.InvitationRepository;
import com.invitemagic.messaging.InvitationMessageService;
import com.invitemagic.messaging.MessageText;
import com.invitemagic.validation.PlainText;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
class WeddingSnapshotReader {
    private final CurrentCustomer customer;
    private final InvitationRepository invitations;
    private final CeremonyService schedules;
    private final InvitationMessageService messages;
    private final JsonMapper json;
    private final SecretKey signingKey;

    WeddingSnapshotReader(CurrentCustomer customer, InvitationRepository invitations, CeremonyService schedules,
            InvitationMessageService messages, JsonMapper json, SecretKey signingKey) {
        this.customer = customer;
        this.invitations = invitations;
        this.schedules = schedules;
        this.messages = messages;
        this.json = json;
        this.signingKey = signingKey;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    WeddingRenderSnapshot read(long id, StoryboardDtos.Options options, CinematicTemplateRegistry.Registered template) {
        var root = invitations.findByIdAndEventCustomerId(id,customer.customerId())
                .orElseThrow(() -> customer.notFound(id)).getEvent();
        String locale = options.locale();
        if (!"en".equals(locale) && !"hi".equals(locale)) throw invalid("Unsupported cinematic language");
        String messageLanguage = options.messageLanguage() == null ? locale : options.messageLanguage();
        String normalizedOverride = optionalText(options.hashtagOverride());
        if (!options.includeHashtag() && normalizedOverride != null) throw invalid("Enable hashtags to use an override");
        String override = MessageText.hashtag(normalizedOverride);
        String closing = optionalText(options.closingText());
        if ((options.closingText() != null && PlainText.hasUnsupportedControl(normalizeLines(options.closingText())))
                || (closing != null && closing.codePointCount(0,closing.length()) > 150)) {
            throw invalid("Cinematic closing text must be at most 150 characters without control characters");
        }

        var schedule = schedules.get(id);
        var selected = select(schedule.ceremonies().stream().map(row -> new WeddingRenderSnapshot.Ceremony(row.id(),
                CeremonyType.valueOf(row.ceremonyType()),row.title(),row.ceremonyDate(),row.startTime(),row.endTime(),
                row.venueName(),row.city())).toList(), options.ceremonyIds());
        var message = messages.storyboardMessage(id,messageLanguage);
        String hashtag = options.includeHashtag() ? (override != null ? override : message.hashtag()) : null;
        var content = new WeddingRenderSnapshot(template.template().templateCode(),template.template().templateVersion(),
                locale,root.getBrideName(),root.getGroomName(),root.getWeddingDate(),
                root.getVenue(),root.getCity(),selected,hashtag,closing,null);

        String fingerprint = fingerprint(new Revision(id, root.getId(), schedule.scheduleVersion(), template.digest(),
                content, messageLanguage, message, options.includeHashtag(), override));
        return new WeddingRenderSnapshot(content.templateCode(),content.templateVersion(),locale,
                content.bride(),content.groom(),content.primaryDate(),
                content.primaryVenue(),content.primaryCity(),selected,hashtag,closing,fingerprint);
    }

    static List<WeddingRenderSnapshot.Ceremony> select(List<WeddingRenderSnapshot.Ceremony> schedule, List<Long> ids) {
        if (ids == null) return schedule;
        var wanted = new HashSet<>(ids);
        if (ids.size() > 30 || wanted.size() != ids.size()) throw invalid("Invalid cinematic ceremony selection");
        var selected = schedule.stream().filter(row -> wanted.contains(row.id())).toList();
        if (selected.size() != wanted.size()) throw invalid("Invalid cinematic ceremony selection");
        return selected;
    }

    private String fingerprint(Revision revision) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(signingKey);
            mac.update("InviteMagic/storyboard/v1\0".getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(json.writeValueAsBytes(revision)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cinematic fingerprint unavailable");
        }
    }

    private static String optionalText(String text) {
        if (text == null) return null;
        String value = PlainText.trim(PlainText.normalize(normalizeLines(text)));
        return value.isEmpty() ? null : value;
    }

    private static String normalizeLines(String text) {
        return text.replace("\r\n","\n").replace('\r','\n');
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);
    }

    private record Revision(long invitation, long wedding, long scheduleVersion, String templateDigest,
            WeddingRenderSnapshot content, String messageLanguage,
            InvitationMessageService.StoryboardMessage message, boolean includeHashtag, String override) {}
}
