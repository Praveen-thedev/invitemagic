import com.invitemagic.database.SchemaInventory;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** SELECT/SHOW only. No Spring startup or Flyway operations. Output contains structure, not business data. */
class InspectDatabaseSchema {
    public static void main(String[] args)throws Exception {
        var local=new Properties();Path file=Path.of(".invitemagic-local.properties");
        if(Files.exists(file))try(var in=Files.newInputStream(file)){local.load(in);}
        String user=System.getenv("INVITEMAGIC_DB_USERNAME"),password=System.getenv("INVITEMAGIC_DB_PASSWORD");
        if(user==null)user=local.getProperty("INVITEMAGIC_DB_USERNAME");if(password==null)password=local.getProperty("INVITEMAGIC_DB_PASSWORD");
        String url=System.getProperty("schema.inventory.url","jdbc:mysql://localhost:3306/invitemagic?serverTimezone=UTC");
        try(var connection=DriverManager.getConnection(url,user,password)){
            connection.setReadOnly(true);
            System.out.println("SERVER_VERSION="+connection.getMetaData().getDatabaseProductVersion());
            var actual=SchemaInventory.snapshot(connection);
            for(var entry:actual.entrySet())System.out.println(entry.getKey()+"="+entry.getValue());
            String expectedFile=System.getProperty("schema.inventory.expected");
            if(expectedFile!=null){
                var expected=new TreeMap<String,String>();for(String line:Files.readAllLines(Path.of(expectedFile))){int separator=line.indexOf('=');if(separator>0)expected.put(line.substring(0,separator),line.substring(separator+1));}
                var differences=SchemaInventory.differences(expected,actual);System.out.println("STRUCTURAL_DIFFERENCES="+differences);
                if(!differences.isEmpty())throw new IllegalStateException("Structural drift requires review; no baseline is permitted");
            }
            try(var q=connection.createStatement();var r=q.executeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'")){r.next();System.out.println("HISTORY_PRESENT="+(r.getInt(1)>0));}
        }
    }
}
