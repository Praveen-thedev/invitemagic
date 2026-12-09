package com.invitemagic.database;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FlywayMigrationTests {
    @TempDir Path temp;
    private Connection open(String url)throws Exception{return DisposableMysql.open(url);}
    private Flyway flyway(String url,String... locations)throws Exception{
        try(var verified=DisposableMysql.open(url)) {
            return Flyway.configure().dataSource(url,DisposableMysql.user(),DisposableMysql.password())
            .locations(locations.length==0?new String[]{"classpath:db/migration"}:locations).baselineOnMigrate(false).cleanDisabled(true).ignoreMigrationPatterns(new String[0]).validateMigrationNaming(true).load();
        }
    }
    private void sql(String url,String sql)throws Exception{try(var c=open(url)){try(var q=c.createStatement()){q.execute(sql);}}}
    private void script(String url,Path file)throws Exception{
        String sql=Files.readString(file).replaceAll("(?m)^\\s*--.*$","");
        for(String command:sql.split(";"))if(!command.isBlank())sql(url,command);
    }
    private SortedMap<String,String> snapshot(String url)throws Exception{try(var c=open(url)){return SchemaInventory.snapshot(c);}}
    private String fresh()throws Exception{String url=DisposableMysql.create("fresh");assertEquals(10,flyway(url).migrate().migrationsExecuted);return url;}

    @Test void premiumReferenceInstallPreservesExistingRowsAndInactiveChoices() throws Exception {
        String url=fresh();
        var reference=Path.of("src/main/resources/db/reference/premium-template-collection.sql");
        sql(url,"INSERT INTO templates(template_code,template_name,active) VALUES('ROYAL_GOLD','Historic Royal Gold',FALSE)");
        script(url,reference);
        sql(url,"UPDATE templates SET active=FALSE,template_name='Local Floral' WHERE template_code='FLORAL_ROMANCE_CARD'");
        script(url,reference);
        try(var connection=open(url);var query=connection.createStatement();
            var result=query.executeQuery("SELECT template_code,template_name,active FROM templates ORDER BY template_code")) {
            var codes=new ArrayList<String>();
            while(result.next()) {
                String code=result.getString(1);
                codes.add(code);
                if(code.equals("ROYAL_GOLD")||code.equals("FLORAL_ROMANCE_CARD")) assertFalse(result.getBoolean(3));
                if(code.equals("FLORAL_ROMANCE_CARD")) assertEquals("Local Floral",result.getString(2));
                if(code.equals("ROYAL_GOLD")) assertEquals("Historic Royal Gold",result.getString(2));
            }
            assertEquals(List.of("BLACK_GOLD_CARD","DIVINE_HERITAGE_CARD","FLORAL_ROMANCE_CARD",
                    "MODERN_ELEGANCE_CARD","ROYAL_GOLD","ROYAL_PALACE_CARD"),codes);
        }
        flyway(url).validate();
    }

    @Test void completeCatalogInstallMatchesResourcesAndPreservesReferencedTemplates() throws Exception {
        var seed = Path.of("docs/sql/INVITEMAGIC_TEMPLATE_CATALOG_SEED.sql");
        var url = fresh();
        com.invitemagic.template.TemplateCatalogResources.verifyBundled();
        sql(url, "INSERT INTO templates(id,template_code,template_name,category,active) VALUES(70,'ROYAL_GOLD','Family Gold','CUSTOM',FALSE)");
        sql(url, "INSERT INTO customers(phone_number) VALUES('988000000000020')");
        sql(url, "INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Palace')");
        sql(url, "INSERT INTO invitations(event_id,template_id,status,png_path) VALUES(1,70,'GENERATED','original.png')");
        script(url, seed);
        var installed = catalogRows(url);
        assertEquals(com.invitemagic.template.TemplateCatalogResources.expectedCodes(), installed.keySet());
        assertEquals(List.of("70", "Family Gold", "CUSTOM", "0"), installed.get("ROYAL_GOLD"));
        assertEquals(7, installed.values().stream().filter(row -> row.getLast().equals("1")).count());
        script(url, seed);
        assertEquals(installed, catalogRows(url));
        assertThrows(SQLException.class, () -> sql(url, """
                INSERT INTO templates(template_code,template_name) VALUES('royal_gold','Duplicate')
                """));
        try (var connection = open(url); var query = connection.createStatement();
             var invitation = query.executeQuery("SELECT template_id,png_path FROM invitations WHERE id=1")) {
            assertTrue(invitation.next());
            assertEquals(70, invitation.getLong(1));
            assertEquals("original.png", invitation.getString(2));
        }
    }

    private Map<String, List<String>> catalogRows(String url) throws Exception {
        var catalog = new TreeMap<String, List<String>>();
        try (var connection = open(url); var query = connection.createStatement();
             var rows = query.executeQuery("SELECT template_code,id,template_name,category,CAST(active AS UNSIGNED) FROM templates")) {
            while (rows.next()) catalog.put(rows.getString(1),
                    List.of(rows.getString(2), rows.getString(3), rows.getString(4), rows.getString(5)));
        }
        return catalog;
    }

    @Test void upgradesV007WithoutPublishingExistingInvitations() throws Exception {
        String url = DisposableMysql.create("website");
        Flyway.configure().configuration(flyway(url).getConfiguration()).target("7").load().migrate();
        sql(url, "INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold')");
        sql(url, "INSERT INTO customers(phone_number) VALUES('988000000000017')");
        sql(url, "INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Palace')");
        sql(url, "INSERT INTO invitations(event_id,template_id,status,png_path) VALUES(1,1,'GENERATED','old.png')");
        assertEquals(3,flyway(url).migrate().migrationsExecuted);
        flyway(url).validate();
        try(var conn=open(url); var query=conn.createStatement(); var rows=query.executeQuery("""
                SELECT png_path, (SELECT COUNT(*) FROM wedding_microsites),
                (SELECT COUNT(*) FROM wedding_microsite_publications) FROM invitations WHERE id=1
                """)) {
            assertTrue(rows.next());
            assertEquals("old.png",rows.getString(1));
            assertEquals(0,rows.getInt(2));
            assertEquals(0,rows.getInt(3));
        }
    }

    @Test void upgradesV008WithoutRewritingExistingStudioDrafts() throws Exception {
        String url=DisposableMysql.create("photo");
        Flyway.configure().configuration(flyway(url).getConfiguration()).target("8").load().migrate();
        sql(url,"INSERT INTO customers(phone_number) VALUES('988000000000018')");
        sql(url,"INSERT INTO invitation_studio_drafts(id,customer_id,revision,payload) VALUES(UUID(),1,4,JSON_OBJECT('format','CARD'))");
        assertEquals(2,flyway(url).migrate().migrationsExecuted);
        flyway(url).validate();
        try(var connection=open(url);var query=connection.createStatement();var rows=query.executeQuery("""
                SELECT revision,JSON_UNQUOTE(JSON_EXTRACT(payload,'$.format')),
                    (SELECT COUNT(*) FROM studio_couple_photos),(SELECT COUNT(*) FROM invitation_personalizations)
                FROM invitation_studio_drafts
                """)) {
            assertTrue(rows.next());assertEquals(4,rows.getLong(1));assertEquals("CARD",rows.getString(2));
            assertEquals(0,rows.getInt(3));assertEquals(0,rows.getInt(4));
        }
    }

    @Test void repairsUntrackedV009MicrositeDriftBeforeExplicitAdoption() throws Exception {
        String untracked = DisposableMysql.create("untracked");
        String canonical = DisposableMysql.create("canonical");
        Flyway.configure().configuration(flyway(canonical).getConfiguration()).target("9").load().migrate();
        String addPublicationForeignKey = """
                ALTER TABLE wedding_microsites ADD CONSTRAINT fk_microsite_active_publication
                    FOREIGN KEY (invitation_id, active_publication)
                    REFERENCES wedding_microsite_publications(invitation_id, id)
                """;
        try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path migration : files.filter(path -> path.getFileName().toString().matches("V00[1-9]__.*\\.sql"))
                    .sorted().toList()) {
                String migrationSql = Files.readString(migration).replaceAll("(?m)^\\s*--.*$", "");
                for (String command : migrationSql.split(";")) {
                    if (command.isBlank() || command.strip().startsWith(
                            "ALTER TABLE wedding_microsites ADD CONSTRAINT fk_microsite_active_publication")) {
                        continue;
                    }
                    sql(untracked, command);
                }
            }
        }
        sql(untracked, "INSERT INTO customers(phone_number) VALUES('988000000000019')");
        sql(untracked, "INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold')");
        sql(untracked, "INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Palace')");
        sql(untracked, """
                INSERT INTO invitations(event_id,template_id,status,png_path,pdf_path,png_key,pdf_key)
                VALUES (1,1,'GENERATED','legacy.png','legacy.pdf',NULL,NULL),
                       (1,1,'GENERATED',NULL,NULL,'managed.png','managed.pdf')
                """);
        sql(untracked, """
                INSERT INTO wedding_microsites(invitation_id,slug,draft_json,version,created_at,updated_at)
                VALUES (1,'legacy-wedding',JSON_OBJECT(),2,NOW(6),NOW(6)),
                       (2,'managed-wedding',JSON_OBJECT(),2,NOW(6),NOW(6))
                """);
        sql(untracked, """
                INSERT INTO wedding_microsite_publications(id,invitation_id,site_version,idempotency_key,
                    request_digest,public_json,published_at)
                VALUES ('00000000-0000-0000-0000-000000000001',1,2,UUID(),REPEAT('a',64),JSON_OBJECT(),NOW(6))
                """);
        sql(untracked, """
                UPDATE wedding_microsites SET active_publication='00000000-0000-0000-0000-000000000001'
                """);
        assertEquals(List.of("wedding_microsites: STRUCTURE_DIFFERS"),
                SchemaInventory.differences(snapshot(canonical), snapshot(untracked)));
        assertThrows(FlywayException.class, () -> flyway(untracked).migrate());
        assertThrows(SQLException.class, () -> sql(untracked, addPublicationForeignKey),
                "MySQL must reject a publication pointer belonging to a different invitation");
        // Correct the intentionally invalid fixture before applying the reviewed constraint.
        sql(untracked, "UPDATE wedding_microsites SET active_publication=NULL WHERE invitation_id=2");
        sql(untracked, addPublicationForeignKey);
        assertEquals(List.of(), SchemaInventory.differences(snapshot(canonical), snapshot(untracked)));

        Flyway.configure().configuration(flyway(untracked).getConfiguration()).baselineVersion("9").load().baseline();
        assertEquals(1, flyway(untracked).migrate().migrationsExecuted);
        flyway(untracked).validate();
        assertEquals(0, flyway(untracked).migrate().migrationsExecuted);
        try (var connection = open(untracked); var query = connection.createStatement()) {
            try (var history = query.executeQuery("SELECT version,type,checksum,success FROM flyway_schema_history ORDER BY installed_rank")) {
                assertTrue(history.next());
                assertEquals("9", history.getString(1));
                assertEquals("BASELINE", history.getString(2));
                assertNull(history.getObject(3));
                assertTrue(history.getBoolean(4));
                assertTrue(history.next());
                assertEquals("010", history.getString(1));
                assertEquals("SQL", history.getString(2));
                assertNotNull(history.getObject(3));
                assertTrue(history.getBoolean(4));
                assertFalse(history.next());
            }
            try (var rows = query.executeQuery("""
                    SELECT i.png_path,i.pdf_path,i.png_key,i.pdf_key,m.active_publication
                    FROM invitations i JOIN wedding_microsites m ON m.invitation_id=i.id ORDER BY i.id
                    """)) {
                assertTrue(rows.next());
                assertEquals("legacy.png", rows.getString(1));
                assertEquals("legacy.pdf", rows.getString(2));
                assertEquals("00000000-0000-0000-0000-000000000001", rows.getString(5));
                assertTrue(rows.next());
                assertEquals("managed.png", rows.getString(3));
                assertEquals("managed.pdf", rows.getString(4));
                assertNull(rows.getString(5));
                assertFalse(rows.next());
            }
        }
    }

    private String manual()throws Exception{
        String url=DisposableMysql.create("legacy");String base=Files.readString(Path.of("src/main/resources/db/mysql-queries.sql"));base=base.substring(base.indexOf("CREATE TABLE customers"));
        for(String command:base.split(";"))if(!command.isBlank())sql(url,command);
        for(String version:List.of("V006","V007","V008","V009","V010","V011")){
            try(var files=Files.list(Path.of("src/main/resources/db/manual"))){script(url,files.filter(p->p.getFileName().toString().startsWith(version)).findFirst().orElseThrow());}
        }
        return url;
    }
    @Test void freshHistoryConstraintsAndRepeatMigrate()throws Exception{
        String url=fresh();assertEquals(30,snapshot(url).size());assertEquals(0,flyway(url).migrate().migrationsExecuted);flyway(url).validate();
        try(var c=open(url);var q=c.createStatement()){
            try(var r=q.executeQuery("SELECT version,checksum,success FROM flyway_schema_history WHERE type='SQL' ORDER BY installed_rank")){for(int i=1;i<=10;i++){assertTrue(r.next());assertEquals(i,Integer.parseInt(r.getString(1)));assertNotNull(r.getObject(2));assertTrue(r.getBoolean(3));}assertFalse(r.next());}
            try(var r=q.executeQuery("SELECT COUNT(*) FROM templates")){r.next();assertEquals(0,r.getInt(1),"Schema migrations must not invent catalog data");}
        }
        sql(url,"INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold Wedding')"); // disposable fixture only
        sql(url,"INSERT INTO customers(phone_number) VALUES('999000000000001')");
        sql(url,"INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Venue')");
        sql(url,"INSERT INTO invitations(event_id,template_id,status) VALUES(1,1,'GENERATED')");
        assertThrows(SQLException.class,()->sql(url,"UPDATE invitations SET language='HI' WHERE id=1"));
        sql(url,"INSERT INTO invitations(event_id,template_id,status,language) VALUES(1,1,'GENERATED','hi')");
        assertThrows(SQLException.class,()->sql(url,"INSERT INTO invitations(event_id,template_id,status) VALUES(99999,1,'GENERATED')"));
        assertThrows(SQLException.class,()->sql(url,"INSERT INTO customers(phone_number) VALUES('999000000000001')"));
        assertThrows(SQLException.class,()->sql(url,"INSERT INTO invitation_rsvps(invitation_id,guest_name,response,attendee_count,created_at,updated_at) VALUES(1,'Guest','ATTENDING',0,NOW(),NOW())"));
        sql(url,"INSERT INTO invitation_guests(invitation_id,guest_name,created_at,updated_at) VALUES(1,'Guest',NOW(),NOW())");
        sql(url,"INSERT INTO invitation_rsvps(invitation_id,guest_name,response,attendee_count,guest_id,submission_key_hash,created_at,updated_at) VALUES(1,'Guest','MAYBE',0,1,'abc',NOW(),NOW())");
        assertThrows(SQLException.class,()->sql(url,"INSERT INTO invitation_rsvps(invitation_id,guest_name,response,attendee_count,guest_id,created_at,updated_at) VALUES(1,'Guest','MAYBE',0,1,NOW(),NOW())"));
        assertThrows(SQLException.class,()->sql(url,"INSERT INTO invitation_rsvps(invitation_id,guest_name,response,attendee_count,submission_key_hash,created_at,updated_at) VALUES(1,'Other','MAYBE',0,'abc',NOW(),NOW())"));
        String ddl=String.join("\n",snapshot(url).values());
        for(String constraint:List.of("uk_share_token","fk_share_guest","fk_share_actor","uk_generation_customer_key","uk_generation_invitation","chk_generation_state","chk_asset_state","ix_invitation_png_key","ix_asset_retention","fk_asset_generation"))assertTrue(ddl.contains(constraint),constraint);
        // Export an entirely empty, Flyway-built business schema for the existing integration suites.
        String regression=fresh();sql(regression,"INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold Wedding')");
        Files.writeString(Path.of("target/task5-regression-url.txt"),regression);
        Files.write(Path.of("target/task5-canonical-schema.txt"),snapshot(regression).entrySet().stream().map(e->e.getKey()+"="+e.getValue()).toList());
    }
    @Test void explicitLegacyBaselineAndStorageUpgradePreserveRowsAndMatchCanonical()throws Exception{
        String legacy=manual(),reference=DisposableMysql.create("reference");
        Flyway.configure().configuration(flyway(reference).getConfiguration()).target("1").load().migrate();
        assertEquals(List.of(),SchemaInventory.differences(snapshot(reference),snapshot(legacy)));
        sql(legacy,"INSERT INTO customers(phone_number) VALUES('988000000000001')");
        sql(legacy,"INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Venue')");
        sql(legacy,"INSERT INTO invitations(event_id,template_id,status,png_path,pdf_path) VALUES(1,1,'GENERATED','historic.png','historic.pdf')");
        sql(legacy,"INSERT INTO user_accounts(login_identifier,password_hash,role,customer_id) VALUES('fixture@example.test','fixture-not-a-login-hash','CUSTOMER',1)");
        sql(legacy,"INSERT INTO invitation_guests(invitation_id,guest_name,created_at,updated_at) VALUES(1,'Fixture guest',NOW(),NOW())");
        sql(legacy,"INSERT INTO invitation_share_links(invitation_id,token_hash,created_at,created_by_user_id,guest_id) VALUES(1,REPEAT('a',64),NOW(),1,1)");
        sql(legacy,"INSERT INTO invitation_rsvp_settings(invitation_id,enabled) VALUES(1,TRUE)");
        sql(legacy,"INSERT INTO invitation_rsvps(invitation_id,guest_name,response,attendee_count,guest_id,submission_key_hash,created_at,updated_at) VALUES(1,'Fixture guest','ATTENDING',2,1,REPEAT('b',64),NOW(),NOW())");
        sql(legacy,"INSERT INTO invitation_generation_operations(customer_id,key_hash,request_fingerprint,invitation_id,state,attempt_token,attempts,lease_until,created_at,updated_at) VALUES(1,REPEAT('c',64),REPEAT('d',64),1,'GENERATED',UUID(),1,NOW(),NOW(),NOW())");
        var before=fixtureRows(legacy);
        assertThrows(FlywayException.class,()->flyway(legacy).migrate());
        Flyway.configure().configuration(flyway(legacy).getConfiguration()).baselineVersion("1").load().baseline();
        assertEquals(9,flyway(legacy).migrate().migrationsExecuted);flyway(legacy).validate();
        assertEquals(before,fixtureRows(legacy));
        try(var c=open(legacy);var q=c.createStatement();var r=q.executeQuery("SELECT status,png_path,pdf_path,png_key,language FROM invitations WHERE id=1")){assertTrue(r.next());assertEquals("GENERATED",r.getString(1));assertEquals("historic.png",r.getString(2));assertEquals("historic.pdf",r.getString(3));assertNull(r.getString(4));assertEquals("en",r.getString(5));}
        assertEquals(List.of(),SchemaInventory.differences(snapshot(fresh()),snapshot(legacy)));
        String task4=manual();script(task4,Path.of("src/main/resources/db/manual/V012__invitation_asset_storage.sql"));
        String v2 = DisposableMysql.create("storage");
        Flyway.configure().configuration(flyway(v2).getConfiguration()).target("2").load().migrate();
        assertEquals(List.of(),SchemaInventory.differences(snapshot(v2),snapshot(task4)));
        Flyway.configure().configuration(flyway(task4).getConfiguration()).baselineVersion("2").load().baseline();assertEquals(8,flyway(task4).migrate().migrationsExecuted);flyway(task4).validate();
        // Structural drift is a separate check from Flyway checksum validation.
        sql(task4,"ALTER TABLE invitation_guests DROP CHECK chk_guest_seats");assertFalse(SchemaInventory.differences(snapshot(fresh()),snapshot(task4)).isEmpty());
    }
    @Test void invitationMessagesUpgradeKeepsExistingInvitationAndEnforcesConstraints() throws Exception {
        String url = DisposableMysql.create("messaging");
        Flyway.configure().configuration(flyway(url).getConfiguration()).target("3").load().migrate();
        sql(url, "INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold Wedding')");
        sql(url, "INSERT INTO customers(phone_number) VALUES('988000000000002')");
        sql(url, "INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Venue')");
        sql(url, "INSERT INTO invitations(event_id,template_id,status,png_path,pdf_path,language) "
                + "VALUES(1,1,'GENERATED','old.png','old.pdf','hi')");
        assertEquals(7, flyway(url).migrate().migrationsExecuted);
        flyway(url).validate();
        try (var connection = open(url); var query = connection.createStatement()) {
            try (var row = query.executeQuery("SELECT png_path,pdf_path,language FROM invitations WHERE id=1")) {
                assertTrue(row.next());
                assertEquals("old.png", row.getString(1));
                assertEquals("old.pdf", row.getString(2));
                assertEquals("hi", row.getString(3));
            }
            try (var rows = query.executeQuery("SELECT COUNT(*) FROM invitation_messages")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
        }
        String insert = "INSERT INTO invitation_messages(invitation_id,language,tone,caption,created_at,updated_at,version) VALUES ";
        sql(url, insert + "(1,'en','SIMPLE','One',NOW(6),NOW(6),0)");
        sql(url, insert + "(1,'hi-Latn','SIMPLE','Two',NOW(6),NOW(6),0)");
        assertThrows(SQLException.class, () -> sql(url, insert + "(1,'en','SIMPLE','Duplicate',NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, insert + "(999,'hi','SIMPLE','Unowned',NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, insert + "(1,'HI','SIMPLE','Bad language',NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, insert + "(1,'hi','CASUAL','Bad tone',NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, "DELETE FROM invitations WHERE id=1"));
    }

    @Test void ceremonyUpgradeFromV004KeepsWeddingAssetsAndMessaging() throws Exception {
        String url = DisposableMysql.create("ceremonies");
        Flyway.configure().configuration(flyway(url).getConfiguration()).target("4").load().migrate();
        sql(url, "INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold Wedding')");
        sql(url, "INSERT INTO customers(phone_number) VALUES('988000000000003')");
        sql(url, "INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Bride','Groom','2099-02-15','Venue')");
        sql(url, "INSERT INTO invitations(event_id,template_id,status,png_path,pdf_path,language) "
                + "VALUES(1,1,'GENERATED','old.png','old.pdf','hi')");
        sql(url, "INSERT INTO invitation_messages(invitation_id,language,tone,caption,hashtag,created_at,updated_at,version) "
                + "VALUES(1,'hi','SIMPLE','à¤¸à¤¾à¤¦à¤° à¤†à¤®à¤‚à¤¤à¥à¤°à¤£','#à¤¶à¥à¤­à¤µà¤¿à¤µà¤¾à¤¹',NOW(6),NOW(6),0)");
        sql(url, "INSERT INTO invitation_asset_versions(id,invitation_id,customer_id,state,reserved_bytes,created_at) "
                + "VALUES('b7759228-da69-4d12-aea1-194f5ca24fc1',1,1,'PUBLISHED',0,NOW(6))");
        assertEquals(6, flyway(url).migrate().migrationsExecuted);
        flyway(url).validate();
        try (var connection = open(url); var query = connection.createStatement()) {
            try (var row = query.executeQuery("SELECT w.ceremony_schedule_version,i.png_path,i.pdf_path,i.language,"
                    + "m.caption,m.hashtag,a.state FROM wedding_events w JOIN invitations i ON i.event_id=w.id "
                    + "JOIN invitation_messages m ON m.invitation_id=i.id JOIN invitation_asset_versions a ON a.invitation_id=i.id")) {
                assertTrue(row.next());
                assertEquals(0, row.getLong(1));
                assertEquals(List.of("old.png","old.pdf","hi","à¤¸à¤¾à¤¦à¤° à¤†à¤®à¤‚à¤¤à¥à¤°à¤£","#à¤¶à¥à¤­à¤µà¤¿à¤µà¤¾à¤¹","PUBLISHED"),
                        List.of(row.getString(2),row.getString(3),row.getString(4),row.getString(5),row.getString(6),row.getString(7)));
            }
            try (var row = query.executeQuery("SELECT COUNT(*) FROM wedding_ceremonies")) {
                assertTrue(row.next());
                assertEquals(0, row.getInt(1));
            }
        }
        String insert = "INSERT INTO wedding_ceremonies(wedding_event_id,ceremony_type,title,ceremony_date,"
                + "display_order,created_at,updated_at,version) VALUES ";
        sql(url, insert + "(1,'HALDI','à¤¹à¤²à¥à¤¦à¥€','2099-02-13',0,NOW(6),NOW(6),0)");
        assertThrows(SQLException.class, () -> sql(url, insert + "(1,'HALDI','Duplicate','2099-02-13',0,NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, insert + "(999,'HALDI','Missing parent','2099-02-13',1,NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, insert + "(1,'haldi','Invalid','2099-02-13',1,NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, insert + "(1,'HALDI','Invalid order','2099-02-13',-1,NOW(6),NOW(6),0)"));
        assertThrows(SQLException.class, () -> sql(url, "UPDATE wedding_ceremonies SET end_time='01:00:00' WHERE wedding_event_id=1"));
        assertThrows(SQLException.class, () -> sql(url, "UPDATE wedding_events SET id=2 WHERE id=1"));
        // Prove the ceremony FK alone prevents deletion on a wedding with no invitation.
        sql(url, "INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Other','Names','2099-02-15','Venue')");
        sql(url, insert + "(2,'CUSTOM','Only ceremony','2099-02-13',0,NOW(6),NOW(6),0)");
        assertThrows(SQLException.class, () -> sql(url, "DELETE FROM wedding_events WHERE id=2"));
    }

    @Test void videoUpgradeFromPopulatedV005KeepsCeremoniesAndStaticAssets() throws Exception {
        String url=DisposableMysql.create("video");
        Flyway.configure().configuration(flyway(url).getConfiguration()).target("5").load().migrate();
        sql(url,"INSERT INTO templates(template_code,template_name) VALUES('ROYAL_GOLD','Royal Gold')");
        sql(url,"INSERT INTO customers(phone_number) VALUES('988000000000015')");
        sql(url,"INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue,ceremony_schedule_version) VALUES(1,'Bride','Groom','2099-02-15','Palace',1)");
        sql(url,"INSERT INTO invitations(event_id,template_id,status,png_path,pdf_path) VALUES(1,1,'GENERATED','legacy.png','legacy.pdf')");
        sql(url,"INSERT INTO wedding_ceremonies(wedding_event_id,ceremony_type,title,ceremony_date,display_order,created_at,updated_at,version) VALUES(1,'WEDDING','Ceremony','2099-02-15',0,NOW(),NOW(),0)");
        assertEquals(5,flyway(url).migrate().migrationsExecuted);
        flyway(url).validate();
        try(var connection=open(url);var query=connection.createStatement();
            var result=query.executeQuery("""
                SELECT i.png_path,i.pdf_path,e.ceremony_schedule_version,c.title,
                    (SELECT COUNT(*) FROM cinematic_render_jobs) jobs,
                    (SELECT COUNT(*) FROM cinematic_video_admission) admission
                FROM invitations i JOIN wedding_events e ON e.id=i.event_id
                    JOIN wedding_ceremonies c ON c.wedding_event_id=e.id
                """)) {
            assertTrue(result.next());
            assertEquals("legacy.png",result.getString(1));
            assertEquals("legacy.pdf",result.getString(2));
            assertEquals(1,result.getInt(3));
            assertEquals("Ceremony",result.getString(4));
            assertEquals(0,result.getInt(5));
            assertEquals(1,result.getInt(6));
        }
    }

    @Test void upgradesV006WithoutChangingExistingDataAndRestoresDraftMetadata() throws Exception {
        String url=DisposableMysql.create("studio");
        Flyway.configure().configuration(flyway(url).getConfiguration()).target("6").load().migrate();
        sql(url,"INSERT INTO customers(phone_number) VALUES('988000000000016')");
        var before=fixtureRows(url);
        assertEquals(4,flyway(url).migrate().migrationsExecuted);
        assertEquals(before,fixtureRows(url));
        assertEquals(0,flyway(url).migrate().migrationsExecuted);
        String insert="INSERT INTO invitation_studio_drafts(id,customer_id,revision,payload) VALUES";
        sql(url,insert+"('2c46841d-78ca-4be1-a868-6f6150fa3711',1,3,JSON_OBJECT('format','CARD'))");
        assertThrows(SQLException.class,()->sql(url,insert+
                "('2c46841d-78ca-4be1-a868-6f6150fa3712',999,0,JSON_OBJECT('format','CARD'))"));
        String restored=fresh();
        sql(restored,"INSERT INTO customers(phone_number) VALUES('988000000000016')");
        try(var source=open(url);var statement=source.createStatement();
            var row=statement.executeQuery("SELECT id,customer_id,revision,payload FROM invitation_studio_drafts");
            var target=open(restored);
            var copy=target.prepareStatement("INSERT INTO invitation_studio_drafts(id,customer_id,revision,payload) VALUES(?,?,?,?)")) {
            assertTrue(row.next());
            for(int i=1;i<=4;i++) copy.setObject(i,row.getObject(i));
            assertEquals(1,copy.executeUpdate());
            try(var result=target.createStatement().executeQuery("SELECT revision,JSON_UNQUOTE(JSON_EXTRACT(payload,'$.format')) FROM invitation_studio_drafts")){
                assertTrue(result.next());
                assertEquals(3,result.getInt(1));
                assertEquals("CARD",result.getString(2));
            }
        }
    }

    private Map<String,List<String>> fixtureRows(String url)throws Exception{
        var result=new TreeMap<String,List<String>>();
        try(var c=open(url);var q=c.createStatement()){
            for(String table:List.of("customers","wedding_events","templates","user_accounts","invitation_guests","invitation_share_links","invitation_rsvp_settings","invitation_rsvps","invitation_generation_operations")){
                var rows=new ArrayList<String>();try(var r=q.executeQuery("SELECT * FROM "+table)){while(r.next()){var values=new ArrayList<String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)if(!r.getMetaData().getColumnLabel(i).equals("ceremony_schedule_version"))values.add(Objects.toString(r.getObject(i)));rows.add(values.toString());}}result.put(table,rows);
            }
        }return result;
    }
    @Test void changedMissingAndDuplicateMigrationsFailLoudly()throws Exception{
        String url=fresh();Path changed=Files.createDirectory(temp.resolve("changed"));
        try(var files=Files.list(Path.of("src/main/resources/db/migration"))) {
            for(var file:files.filter(p->p.toString().endsWith(".sql")).toList()) Files.copy(file,changed.resolve(file.getFileName()));
        }
        Files.writeString(changed.resolve("V002__immutable_asset_storage.sql"),"\nSELECT 1;",StandardOpenOption.APPEND);
        assertThrows(FlywayException.class,()->flyway(url,"filesystem:"+changed).validate());
        Path missing=Files.createDirectory(temp.resolve("missing"));Files.copy(Path.of("src/main/resources/db/migration/V001__canonical_pre_storage_schema.sql"),missing.resolve("V001__canonical_pre_storage_schema.sql"));
        assertThrows(FlywayException.class,()->flyway(url,"filesystem:"+missing).validate());
        Files.writeString(missing.resolve("V001__duplicate.sql"),"SELECT 1;");assertThrows(FlywayException.class,()->flyway(url,"filesystem:"+missing).migrate());
        assertTrue(flyway(url).getConfiguration().isCleanDisabled());
    }
    @Test void failedMysqlDdlRemainsVisibleAndWrongTargetsAreRejected()throws Exception{
        String url=DisposableMysql.create("failure");Path scripts=Files.createDirectory(temp.resolve("failure"));
        Files.writeString(scripts.resolve("V001__partial.sql"),"CREATE TABLE partial_evidence(id BIGINT PRIMARY KEY); ALTER TABLE table_that_does_not_exist ADD COLUMN x INT;");
        assertThrows(FlywayException.class,()->flyway(url,"filesystem:"+scripts).migrate());
        assertTrue(snapshot(url).containsKey("partial_evidence"),"MySQL DDL is not transactionally rolled back");
        assertThrows(FlywayException.class,()->flyway(url,"filesystem:"+scripts).validate());
        var connection=org.mockito.Mockito.mock(Connection.class);var metadata=org.mockito.Mockito.mock(DatabaseMetaData.class);
        org.mockito.Mockito.when(connection.getMetaData()).thenReturn(metadata);org.mockito.Mockito.when(metadata.getURL()).thenReturn("jdbc:mysql://localhost:3306/invitemagic");
        assertThrows(IllegalStateException.class,()->DisposableMysql.verify(connection));
    }
}
