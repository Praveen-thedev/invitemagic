import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Explicit opt-in test setup. Refuses any server except the isolated target/ instance on port 13307. */
class SetupGenerationTestDatabase {
    static void script(Connection c,Path file) throws Exception {
        String sql=Files.readString(file).replaceAll("(?m)^\\s*--.*$","");
        for(String command:sql.split(";")) if(!command.isBlank()) try(var s=c.createStatement()) { s.execute(command); }
    }
    public static void main(String[] args) throws Exception {
        if(args.length>1 || (args.length==1 && !args[0].equals("--shutdown")&&!args[0].equals("--storage"))) throw new IllegalArgumentException("Only --storage or --shutdown is supported");
        boolean storage=args.length==1&&args[0].equals("--storage");
        Path root=Path.of("target/task3-mysql-path.txt");
        Path expected=Path.of(Files.readString(root).strip()).toRealPath();
        if(!expected.startsWith(Path.of("target").toRealPath())) throw new IllegalStateException("Test data directory must be under target");
        try(var c=DriverManager.getConnection("jdbc:mysql://127.0.0.1:13307/?serverTimezone=UTC","root","")) {
            try(var s=c.createStatement();var r=s.executeQuery("SELECT @@datadir")) {
                r.next(); if(!Path.of(r.getString(1)).toRealPath().equals(expected)) throw new IllegalStateException("Refusing DDL: not the disposable server");
            }
            if(args.length==1&&args[0].equals("--shutdown")) {
                try(var s=c.createStatement()) { s.execute("SHUTDOWN"); }
                System.out.println("Stopped verified disposable MySQL server on port 13307");
                return;
            }
            String suffix=UUID.randomUUID().toString().replace("-","").substring(0,12);
            for(String kind:List.of("clean","upgrade")) {
                String database=(storage?"invite_task4_":"invite_task3_")+kind+"_"+suffix;
                try(var s=c.createStatement()) { s.execute("CREATE DATABASE "+database+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"); }
                c.setCatalog(database);
                String base=Files.readString(Path.of("src/main/resources/db/mysql-queries.sql"));
                base=base.substring(base.indexOf("CREATE TABLE customers"));
                for(String command:base.split(";")) if(!command.isBlank()) try(var s=c.createStatement()) { s.execute(command); }
                for(String migration:List.of("V006__user_accounts.sql","V007__invitation_share_links.sql","V008__invitation_rsvps.sql","V009__rsvp_idempotency.sql","V010__invitation_guests.sql"))
                    script(c,Path.of("src/main/resources/db/manual",migration));
                if(kind.equals("upgrade")) try(var s=c.createStatement()) {
                    s.executeUpdate("INSERT INTO customers(phone_number,customer_name) VALUES('900000000000000','Legacy fixture')");
                    s.executeUpdate("INSERT INTO wedding_events(customer_id,bride_name,groom_name,wedding_date,venue) VALUES(1,'Legacy bride','Legacy groom','2099-02-15','Legacy venue')");
                    s.executeUpdate("INSERT INTO invitations(event_id,template_id,status,png_path,pdf_path) VALUES(1,1,'GENERATED','legacy.png','legacy.pdf')");
                }
                script(c,Path.of("src/main/resources/db/manual/V011__invitation_generation_operations.sql"));
                if(storage){
                    script(c,Path.of("src/main/resources/db/manual/V012__invitation_asset_storage.sql"));
                    try(var columns=c.getMetaData().getColumns(database,null,"invitations","png_key")){if(!columns.next())throw new AssertionError("Missing stable key column");}
                }
                if(kind.equals("upgrade")) try(var s=c.createStatement();var r=s.executeQuery("SELECT count(*) FROM invitations WHERE id=1 AND png_path='legacy.png' AND status='GENERATED'")) {
                    r.next(); if(r.getInt(1)!=1) throw new AssertionError("Legacy data changed during upgrade");
                }
                var unique=new HashSet<String>();
                try(var r=c.getMetaData().getIndexInfo(database,null,"invitation_generation_operations",true,false)) {
                    while(r.next()) if("uk_generation_customer_key".equals(r.getString("INDEX_NAME"))) unique.add(r.getString("COLUMN_NAME"));
                }
                if(!unique.equals(Set.of("customer_id","key_hash"))) throw new AssertionError("Missing idempotency unique constraint");
                try(var r=c.getMetaData().getImportedKeys(database,null,"invitation_generation_operations")) {
                    int foreignKeys=0; while(r.next()) foreignKeys++;
                    if(foreignKeys!=2) throw new AssertionError("Missing generation foreign keys");
                }
                System.out.println("PASS "+kind+" baseline + V011"+(storage?" + V012":"")+"; legacy metadata preserved; schema="+database);
                if(kind.equals("clean")) Files.writeString(Path.of(storage?"target/task4-test-url.txt":"target/task3-test-url.txt"),"jdbc:mysql://127.0.0.1:13307/"+database+"?serverTimezone=UTC");
            }
        }
    }
}
