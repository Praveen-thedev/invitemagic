package com.invitemagic.studio;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.personalization.CouplePhotos;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static com.invitemagic.studio.StudioDraft.*;

@Repository
class StudioDraftStore {
    record Row(View view, String payload, String key) {}

    private final JdbcClient db;
    private final CurrentCustomer customer;
    private final JsonMapper json;
    private final CouplePhotos photos;
    private final com.invitemagic.billing.ProjectAccess access;

    StudioDraftStore(JdbcClient db, CurrentCustomer customer, JsonMapper json,CouplePhotos photos,com.invitemagic.billing.ProjectAccess access) {
        this.db=db;
        this.customer=customer;
        this.json=json;
        this.photos=photos;
        this.access=access;
    }

    @Transactional
    View create() {
        long owner=customer.customerId();
        db.sql("SELECT id FROM customers WHERE id=? FOR UPDATE").param(owner).query(Long.class).single();
        int active=db.sql("""
            SELECT COUNT(*) FROM invitation_studio_drafts WHERE customer_id=? AND status IN ('DRAFT','SUBMITTING')
            """).param(owner).query(Integer.class).single();
        if(active>=10) throw problem(HttpStatus.CONFLICT,"Finish or discard a draft before starting another");
        UUID id=UUID.randomUUID();
        db.sql("INSERT INTO invitation_studio_drafts(id,customer_id,payload,billing_required) VALUES (?,?,?,?)")
                .params(id.toString(),owner,json.writeValueAsString(Payload.empty()),access.newProjectsRequirePayment()).update();
        return read(id,false).view();
    }

    Page list(int page, int size) {
        if(page<0 || page>10000 || size<1 || size>50) throw problem(HttpStatus.BAD_REQUEST,"Invalid draft page");
        List<Summary> entries=db.sql("""
            SELECT id,step,status,JSON_UNQUOTE(JSON_EXTRACT(payload,'$.format')) format,invitation_id,updated_at
            FROM invitation_studio_drafts WHERE customer_id=? AND status <> 'DISCARDED'
            ORDER BY updated_at DESC,id DESC LIMIT ? OFFSET ?
            """).params(customer.customerId(),size+1,page*size).query((rs,i)->new Summary(
                UUID.fromString(rs.getString("id")),rs.getString("step"),State.valueOf(rs.getString("status")),
                Format.valueOf(rs.getString("format")),rs.getObject("invitation_id",Long.class),
                rs.getTimestamp("updated_at").toInstant())).list();
        return new Page(entries.stream().limit(size).toList(),entries.size()>size);
    }

    Row read(UUID id, boolean lock) {
        String sql="SELECT * FROM invitation_studio_drafts WHERE id=? AND customer_id=? AND status <> 'DISCARDED'";
        return db.sql(lock?sql+" FOR UPDATE":sql).params(id.toString(),customer.customerId()).query((rs,i)->{
            String payload=rs.getString("payload");
            return new Row(new View(id,rs.getLong("revision"),rs.getString("step"),State.valueOf(rs.getString("status")),
                    json.readValue(payload,Payload.class),rs.getString("preview_hash"),
                    rs.getObject("invitation_id",Long.class),rs.getString("video_job_id"),
                    rs.getTimestamp("updated_at").toInstant()),payload,rs.getString("submission_key"));
        }).optional().orElseThrow(()->problem(HttpStatus.NOT_FOUND,"Invitation draft not found"));
    }

    @Transactional
    View save(UUID id, Save save) {
        var original=editable(read(id,true),save.revision());
        if(!original.view().payload().equals(save.payload()) &&
                db.sql("SELECT COUNT(*) FROM billing_orders WHERE draft_id=? AND state<>'PAID'")
                        .param(id.toString()).query(Integer.class).single()>0)
            throw problem(HttpStatus.CONFLICT,"Finish or resolve the payment before editing this draft");
        var personalization=save.payload().personalization();
        if(personalization!=null && personalization.photo()!=null) photos.pin(id,personalization.photo());
        boolean unchanged=original.view().payload().equals(save.payload()) && original.view().step().equals(save.step());
        db.sql("""
            UPDATE invitation_studio_drafts SET payload=?,step=?,revision=revision+?,
                preview_hash=CASE WHEN ? THEN preview_hash ELSE NULL END,updated_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND customer_id=?
            """).params(json.writeValueAsString(save.payload()),save.step(),unchanged?0:1,unchanged,
                id.toString(),customer.customerId()).update();
        return read(id,false).view();
    }

    @Transactional
    void discard(UUID id, long revision) {
        editable(read(id,true),revision);
        if(db.sql("SELECT COUNT(*) FROM billing_orders WHERE draft_id=?").param(id.toString()).query(Integer.class).single()>0)
            throw problem(HttpStatus.CONFLICT,"A draft with a payment order cannot be discarded");
        db.sql("UPDATE invitation_studio_drafts SET status='DISCARDED',updated_at=CURRENT_TIMESTAMP(6) WHERE id=? AND customer_id=?")
                .params(id.toString(),customer.customerId()).update();
        photos.releaseUnused(id,null);
    }

    @Transactional
    void review(UUID id, long revision, String hash) {
        editable(read(id,true),revision);
        db.sql("UPDATE invitation_studio_drafts SET preview_hash=? WHERE id=? AND customer_id=?")
                .params(hash,id.toString(),customer.customerId()).update();
    }

    @Transactional
    View accept(UUID id, Submit submit, UUID key) {
        var row=read(id,true);
        var draft=row.view();
        if(draft.revision()!=submit.revision() || !submit.fingerprint().equals(draft.fingerprint())) throw stale();
        if(draft.status()!=State.DRAFT) {
            if(!key.toString().equals(row.key())) throw stale();
            return draft;
        }
        try {
            db.sql("""
                UPDATE invitation_studio_drafts SET submission_key=?,status='SUBMITTING',updated_at=CURRENT_TIMESTAMP(6)
                WHERE id=? AND customer_id=?
                """).params(key.toString(),id.toString(),customer.customerId()).update();
        } catch(DuplicateKeyException e) {
            throw problem(HttpStatus.CONFLICT,"Generation key already belongs to another draft");
        }
        return read(id,false).view();
    }

    void attach(UUID id, long invitation, java.util.Map<UUID,Long> mapping) {
        db.sql("""
            UPDATE invitation_studio_drafts SET invitation_id=?,event_mapping=?,updated_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND customer_id=?
            """).params(invitation,json.writeValueAsString(mapping),id.toString(),customer.customerId()).update();
    }

    void finish(UUID id, String job) {
        var settings=read(id,false).view().payload().personalization();
        db.sql("""
            UPDATE invitation_studio_drafts SET status='SUBMITTED',video_job_id=?,updated_at=CURRENT_TIMESTAMP(6)
            WHERE id=? AND customer_id=?
            """).param(job).param(id.toString()).param(customer.customerId()).update();
        photos.releaseUnused(id,settings==null?null:settings.photo());
    }

    static Row editable(Row row, long revision) {
        if(row.view().status()!=State.DRAFT || row.view().revision()!=revision) throw stale();
        return row;
    }

    static ResponseStatusException stale() { return problem(HttpStatus.CONFLICT,"Draft changed; reload before continuing"); }
    static ResponseStatusException problem(HttpStatus status, String message) { return new ResponseStatusException(status,message); }
}
