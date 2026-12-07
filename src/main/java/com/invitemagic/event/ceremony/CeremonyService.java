package com.invitemagic.event.ceremony;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.event.WeddingEvent;
import com.invitemagic.event.WeddingEventRepository;
import com.invitemagic.invitation.InvitationRepository;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.event.ceremony.CeremonyDtos.*;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CeremonyService {
    static final int LIMIT = 30;
    static final String CONFLICT = "Ceremony schedule changed or is being updated; reload before saving";
    private final CurrentCustomer customers;
    private final InvitationRepository invitations;
    private final WeddingEventRepository weddings;
    private final WeddingCeremonyRepository ceremonies;
    private final EntityManager entityManager;

    CeremonyService(CurrentCustomer customers, InvitationRepository invitations, WeddingEventRepository weddings,
            WeddingCeremonyRepository ceremonies, EntityManager entityManager) {
        this.customers = customers;
        this.invitations = invitations;
        this.weddings = weddings;
        this.ceremonies = ceremonies;
        this.entityManager = entityManager;
    }

    public Schedule get(long invitationId) {
        var wedding = invitations.findByIdAndEventCustomerId(invitationId, customers.customerId())
                .orElseThrow(() -> customers.notFound(invitationId)).getEvent();
        return snapshot(wedding, rows(wedding));
    }

    public static Item validateStudioEvent(Write request) {
        var fields=CeremonyFields.from(request);
        return new Item(null,fields.type().name(),fields.title(),fields.date(),
                fields.start()==null?null:fields.start().toString(),fields.end()==null?null:fields.end().toString(),
                fields.venue(),null,fields.city(),null,null,null,null,0,null,null,0);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Schedule installStudioSchedule(long invitationId,List<Write> proposed) {
        if(proposed.size()>LIMIT) throw problem(HttpStatus.BAD_REQUEST,"Wedding ceremony limit reached");
        var wedding=lockOwned(invitationId);
        requireScheduleVersion(wedding,0L);
        var existing=rows(wedding);
        if(!existing.isEmpty()) throw conflict();
        if(proposed.isEmpty()) return snapshot(wedding,existing);
        var added=new ArrayList<WeddingCeremony>();
        for(var event:proposed) added.add(ceremonies.save(new WeddingCeremony(wedding,CeremonyFields.from(event),added.size())));
        return changed(wedding,added);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Schedule add(long invitationId, Write request) {
        var wedding = lockOwned(invitationId);
        requireScheduleVersion(wedding, request.scheduleVersion());
        if (request.version() != null) throw problem(HttpStatus.BAD_REQUEST, "New ceremonies do not have a row version");
        var rows = new ArrayList<>(rows(wedding));
        if (rows.size() >= LIMIT) throw problem(HttpStatus.BAD_REQUEST, "Wedding ceremony limit reached");
        rows.add(ceremonies.save(new WeddingCeremony(wedding, CeremonyFields.from(request), rows.size())));
        return changed(wedding, rows);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Schedule edit(long invitationId, long ceremonyId, Write request) {
        var wedding = lockOwned(invitationId);
        var rows = rows(wedding);
        var row = requireRow(rows, ceremonyId);
        requireScheduleVersion(wedding, request.scheduleVersion());
        requireRowVersion(row, request.version());
        var fields = CeremonyFields.from(request);
        if (fields.equals(row.fields())) return snapshot(wedding, rows);
        row.edit(fields);
        return changed(wedding, rows);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Schedule delete(long invitationId, long ceremonyId, long scheduleVersion, long version) {
        var wedding = lockOwned(invitationId);
        var rows = new ArrayList<>(rows(wedding));
        var row = requireRow(rows, ceremonyId);
        requireScheduleVersion(wedding, scheduleVersion);
        requireRowVersion(row, version);
        ceremonies.delete(row);
        rows.remove(row);
        ceremonies.flush();
        applyPositions(rows);
        return changed(wedding, rows);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Schedule reorder(long invitationId, Reorder request) {
        var wedding = lockOwned(invitationId);
        requireScheduleVersion(wedding, request.scheduleVersion());
        var current = rows(wedding);
        var ordered = permutation(current, request.ceremonyIds());
        if (ordered.equals(current)) return snapshot(wedding, current);
        applyPositions(ordered);
        return changed(wedding, ordered);
    }

    // The invitation editor already holds both the invitation and source wedding locks.
    @Transactional(propagation = Propagation.MANDATORY)
    public void copyForInvitationEdit(WeddingEvent source, WeddingEvent target) {
        var existing = rows(source);
        if (source.getCeremonyScheduleVersion() == 0 && existing.isEmpty()) return;
        ceremonies.saveAll(existing.stream().map(row -> new WeddingCeremony(target, row.fields(), row.order())).toList());
        advance(target, source.getCeremonyScheduleVersion() + 1);
    }

    private WeddingEvent lockOwned(long id) {
        var invitation = invitations.findOwnedForUpdate(id, customers.customerId())
                .orElseThrow(() -> customers.notFound(id));
        return weddings.lockForUpdate(invitation.getEvent().getId())
                .orElseThrow(() -> customers.notFound(id));
    }

    private List<WeddingCeremony> rows(WeddingEvent wedding) {
        return ceremonies.findByWeddingIdOrderByDisplayOrderAscIdAsc(wedding.getId());
    }

    private static WeddingCeremony requireRow(List<WeddingCeremony> rows, long id) {
        return rows.stream().filter(row -> row.id() == id).findFirst()
                .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "Wedding ceremony not found"));
    }

    static List<WeddingCeremony> permutation(List<WeddingCeremony> current, List<Long> ids) {
        if (ids == null || ids.size() != current.size()) throw badOrder();
        var remaining = new HashMap<Long, WeddingCeremony>();
        current.forEach(row -> remaining.put(row.id(), row));
        var result = new ArrayList<WeddingCeremony>(ids.size());
        for (Long id : ids) {
            var row = remaining.remove(id);
            if (row == null) throw badOrder();
            result.add(row);
        }
        return result;
    }

    private void applyPositions(List<WeddingCeremony> ordered) {
        var moved = new ArrayList<Integer>();
        for (int index = 0; index < ordered.size(); index++) {
            var row = ordered.get(index);
            if (row.order() != index) {
                moved.add(index);
                row.moveTo(row.order() + LIMIT);
            }
        }
        if (moved.isEmpty()) return;
        ceremonies.flush();
        moved.forEach(index -> ordered.get(index).moveTo(index));
        ceremonies.flush();
    }

    private Schedule changed(WeddingEvent wedding, List<WeddingCeremony> rows) {
        ceremonies.flush();
        advance(wedding, wedding.getCeremonyScheduleVersion() + 1);
        return snapshot(wedding, rows);
    }

    private void advance(WeddingEvent wedding, long next) {
        if (weddings.advanceCeremonySchedule(wedding.getId(), wedding.getCeremonyScheduleVersion(), next) != 1) {
            throw conflict();
        }
        // The targeted update bypasses dirty checking; resynchronize the managed instance.
        entityManager.refresh(wedding);
    }

    private static Schedule snapshot(WeddingEvent wedding, List<WeddingCeremony> rows) {
        return new Schedule(wedding.getCeremonyScheduleVersion(),
                new Primary(wedding.getWeddingDate(), wedding.getVenue(), wedding.getCity()),
                rows.stream().map(WeddingCeremony::toDto).toList());
    }

    private static void requireScheduleVersion(WeddingEvent wedding, Long expected) {
        requireVersion(expected, wedding.getCeremonyScheduleVersion());
    }

    private static void requireRowVersion(WeddingCeremony row, Long expected) {
        requireVersion(expected, row.version());
    }

    private static void requireVersion(Long expected, long actual) {
        if (expected == null || expected < 0) {
            throw problem(HttpStatus.BAD_REQUEST, "A nonnegative ceremony version is required");
        }
        if (expected != actual) throw conflict();
    }

    private static ResponseStatusException badOrder() {
        return problem(HttpStatus.BAD_REQUEST, "Order must contain all wedding ceremonies exactly once");
    }

    private static ResponseStatusException conflict() {
        return problem(HttpStatus.CONFLICT, CONFLICT);
    }

    private static ResponseStatusException problem(HttpStatus status, String detail) {
        return new ResponseStatusException(status, detail);
    }
}
