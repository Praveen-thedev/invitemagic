package com.invitemagic.personalization;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import static com.invitemagic.personalization.Personalization.*;

@Repository
public class InvitationPersonalizations {
    private final JdbcTemplate db;

    public InvitationPersonalizations(JdbcTemplate db) { this.db=db; }

    public void attach(long invitation,Design design) {
        if(design==null) return;
        db.update("INSERT INTO invitation_personalizations(invitation_id,photo_id,settings) VALUES(?,?,?)",
                invitation,design.photo()==null?null:design.photo().id().toString(),json(design));
    }

    public Design forInvitation(long invitation) {
        return db.query("SELECT settings FROM invitation_personalizations WHERE invitation_id=?",
                (rs,i)->fromJson(rs.getString(1)),invitation).stream().findFirst().orElse(null);
    }
}
