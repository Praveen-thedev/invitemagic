package com.invitemagic.personalization;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.storage.InvitationAssetStore;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import static com.invitemagic.personalization.Personalization.*;

@Service
public class CouplePhotos {
    private static final Logger LOG=LoggerFactory.getLogger(CouplePhotos.class);
    private static final String COLUMNS="id,width,height,byte_count,sha256,removed_at";
    private final JdbcTemplate db;
    private final InvitationAssetStore store;
    private final CurrentCustomer current;

    public CouplePhotos(JdbcTemplate db,InvitationAssetStore store,CurrentCustomer current) {
        this.db=db;this.store=store;this.current=current;
    }

    public record View(UUID id,int width,int height) {}
    private record Row(View view,int size,String digest,boolean removed) {}
    private record Draft(String status,String photo) {}

    public List<View> list(UUID draft) {
        long owner=current.customerId();
        requireDraft(draft,owner,false);
        return db.query("SELECT "+COLUMNS+" FROM studio_couple_photos WHERE draft_id=? AND customer_id=? AND removed_at IS NULL ORDER BY created_at DESC,id",
                (row,i)->row(row).view(),draft.toString(),owner);
    }

    @Transactional
    public View upload(UUID draft,UUID key,CouplePhotoCodec.Normalized photo) {
        long owner=current.customerId();
        db.queryForObject("SELECT id FROM customers WHERE id=? FOR UPDATE",Long.class,owner);
        editable(requireDraft(draft,owner,true));
        var prior=db.query("SELECT "+COLUMNS+" FROM studio_couple_photos WHERE draft_id=? AND customer_id=? AND upload_key=?",
                (row,i)->row(row),draft.toString(),owner,key.toString()).stream().findFirst();
        if(prior.isPresent()) {
            var original=prior.get();
            if(original.removed() || !original.digest().equals(photo.digest())) throw conflict("Photo upload key was already used");
            bytes(original);
            return original.view();
        }
        int owned=db.queryForObject("SELECT COUNT(*) FROM studio_couple_photos WHERE customer_id=? AND removed_at IS NULL",Integer.class,owner);
        int inDraft=db.queryForObject("SELECT COUNT(*) FROM studio_couple_photos WHERE draft_id=? AND removed_at IS NULL",Integer.class,draft.toString());
        if(owned>=64 || inDraft>=6) throw conflict("Photo storage limit reached");
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO studio_couple_photos(id,draft_id,customer_id,upload_key,byte_count,width,height,sha256) VALUES(?,?,?,?,?,?,?,?)",
                id.toString(),draft.toString(),owner,key.toString(),photo.jpeg().length,photo.width(),photo.height(),photo.digest());
        try {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) { if(status==STATUS_ROLLED_BACK) deleteBytes(id); }
            });
            store.putPhoto(id,photo.jpeg());
        } catch(IOException e) { throw unavailable(); }
        return new View(id,photo.width(),photo.height());
    }

    @Transactional(readOnly=true)
    public byte[] ownedBytes(UUID draft,UUID id) {
        long owner=current.customerId();
        requireDraft(draft,owner,false);
        return bytes(owned(draft,id,owner));
    }

    public PhotoPin pin(UUID draft,UUID id) {
        Row row=owned(draft,id,current.customerId());
        return new PhotoPin(id,row.digest());
    }

    public Art art(Design design) {
        if(design==null) return null;
        validatePinned(design,null,null);
        if(design.photo()==null) return new Art(design,null);
        var pin=design.photo();
        Row row=db.query("SELECT "+COLUMNS+" FROM studio_couple_photos WHERE id=? AND sha256=? AND removed_at IS NULL",
                (result,i)->row(result),pin.id().toString(),pin.digest()).stream().findFirst().orElseThrow(CouplePhotos::missing);
        try {
            var picture=ImageIO.read(new ByteArrayInputStream(bytes(row)));
            if(picture==null || picture.getWidth()!=row.view().width() || picture.getHeight()!=row.view().height()) throw unavailable();
            return new Art(design,Artwork.crop(picture,design.settings().crop()));
        } catch(IOException e) { throw unavailable(); }
    }

    @Transactional
    public void remove(UUID draft,UUID id) {
        long owner=current.customerId();
        Draft row=requireDraft(draft,owner,true);
        editable(row);
        if(id.toString().equals(row.photo())) throw conflict("Remove the photo from the draft before deleting it");
        int removed=db.update("UPDATE studio_couple_photos SET removed_at=UTC_TIMESTAMP(6) WHERE id=? AND draft_id=? AND customer_id=? AND removed_at IS NULL",
                id.toString(),draft.toString(),owner);
        if(removed==1) purgeAfterCommit(List.of(id));
        else if(db.queryForObject("SELECT COUNT(*) FROM studio_couple_photos WHERE id=? AND draft_id=? AND customer_id=?",
                Integer.class,id.toString(),draft.toString(),owner)==0) throw missing();
    }

    /** Called with the owning draft locked. The accepted photo remains pinned for card and video retries. */
    public void releaseUnused(UUID draft,UUID keep) {
        var ids=db.query("SELECT id FROM studio_couple_photos WHERE draft_id=? AND removed_at IS NULL",
                (rs,i)->UUID.fromString(rs.getString(1)),draft.toString()).stream().filter(id->!id.equals(keep)).toList();
        for(UUID id:ids) db.update("UPDATE studio_couple_photos SET removed_at=UTC_TIMESTAMP(6) WHERE id=? AND removed_at IS NULL",id.toString());
        if(!ids.isEmpty()) purgeAfterCommit(ids);
    }

    @Scheduled(fixedDelay=60000,initialDelay=60000)
    void retryPurge() {
        db.query("SELECT id FROM studio_couple_photos WHERE removed_at IS NOT NULL AND purged_at IS NULL ORDER BY removed_at,id LIMIT 20",
                (rs,i)->UUID.fromString(rs.getString(1))).forEach(this::purge);
    }

    private void purgeAfterCommit(List<UUID> ids) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { ids.forEach(CouplePhotos.this::deleteBytes); }
        });
    }

    private void purge(UUID id) {
        if(deleteBytes(id)) db.update("UPDATE studio_couple_photos SET purged_at=UTC_TIMESTAMP(6) WHERE id=? AND removed_at IS NOT NULL",id.toString());
    }

    private boolean deleteBytes(UUID id) {
        try { store.removePhoto(id);return true; }
        catch(IOException e) { LOG.warn("event=studio_photo_removal_delayed");return false; }
    }

    private Draft requireDraft(UUID draft,long owner,boolean lock) {
        return db.query("""
                SELECT status, JSON_UNQUOTE(JSON_EXTRACT(payload,'$.personalization.photo')) AS selected
                FROM invitation_studio_drafts WHERE id=? AND customer_id=? AND status <> 'DISCARDED'
                """+(lock?" FOR UPDATE":""),(rs,i)->new Draft(rs.getString(1),rs.getString(2)),draft.toString(),owner)
                .stream().findFirst().orElseThrow(CouplePhotos::missing);
    }

    private static void editable(Draft row) {
        if(!row.status().equals("DRAFT")) throw conflict("This photograph belongs to an accepted invitation");
    }

    private Row owned(UUID draft,UUID id,long owner) {
        return db.query("SELECT "+COLUMNS+" FROM studio_couple_photos WHERE id=? AND draft_id=? AND customer_id=? AND removed_at IS NULL",
                (rs,i)->row(rs),id.toString(),draft.toString(),owner).stream().findFirst().orElseThrow(CouplePhotos::missing);
    }

    private byte[] bytes(Row row) {
        try {
            byte[] bytes=store.readPhoto(row.view().id());
            if(bytes.length!=row.size() || !digest(bytes).equals(row.digest())) throw unavailable();
            return bytes;
        } catch(IOException e) { throw unavailable(); }
    }

    private static Row row(ResultSet rs) throws SQLException {
        return new Row(new View(UUID.fromString(rs.getString("id")),rs.getInt("width"),rs.getInt("height")),
                rs.getInt("byte_count"),rs.getString("sha256"),rs.getObject("removed_at")!=null);
    }

    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"Couple photograph is unavailable"); }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.CONFLICT,"Couple photograph is unavailable"); }
    private static ResponseStatusException conflict(String reason) { return new ResponseStatusException(HttpStatus.CONFLICT,reason); }
}
