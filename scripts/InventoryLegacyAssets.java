import com.invitemagic.storage.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Pre-V012 read-only operator inventory; no Spring startup, DDL, file copies, markers or deletion. */
class InventoryLegacyAssets {
    public static void main(String[] args)throws Exception {
        var app=new Properties();try(var input=Files.newInputStream(Path.of("src/main/resources/application.properties"))){app.load(input);}
        var local=new Properties();Path config=Path.of(".invitemagic-local.properties");if(Files.exists(config))try(var input=Files.newInputStream(config)){local.load(input);}
        String user=System.getenv("INVITEMAGIC_DB_USERNAME"),password=System.getenv("INVITEMAGIC_DB_PASSWORD");
        if(user==null)user=local.getProperty("INVITEMAGIC_DB_USERNAME");if(password==null)password=local.getProperty("INVITEMAGIC_DB_PASSWORD");
        String url=System.getProperty("storage.inventory.jdbc-url",app.getProperty("spring.datasource.url"));
        String root=System.getProperty("storage.inventory.legacy-root",app.getProperty("app.storage.location"));root=Path.of(root).toAbsolutePath().normalize().toString();
        var policy=new AssetStorageProperties("local",root,root,System.getProperty("storage.inventory.original-root"),true,false,20971520,10000000,0,2592000,100,5000,5,false,false);
        var legacy=new LegacyAssetResolver(policy);var counts=new TreeMap<String,Integer>();var references=new HashMap<String,Integer>();
        try(var c=DriverManager.getConnection(url,user,password)){
            c.setReadOnly(true);
            try(var s=c.createStatement();var r=s.executeQuery("SELECT id,status,png_path,pdf_path FROM invitations ORDER BY id LIMIT 1000")){
                while(r.next())for(var kind:AssetKind.values()){
                    String reference=r.getString(kind==AssetKind.PNG?3:4),result;
                    if(reference==null||reference.isBlank())result="NO_LEGACY_REFERENCE";
                    else{
                        references.merge(reference,1,Integer::sum);
                        try{legacy.path(reference);result="LEGACY_VALID";}
                        catch(NoSuchFileException missing){result="MISSING";}
                        catch(Exception invalid){result="INVALID_OR_OUTSIDE_ROOT";}
                        if(result.equals("LEGACY_VALID"))try{legacy.read(reference,kind);}catch(Exception corrupt){result="CORRUPT_OR_UNREADABLE";}
                    }
                    counts.merge(kind.name()+"_"+result,1,Integer::sum);
                }
            }
        }
        System.out.println("Bounded read-only legacy inventory (maximum 1000 rows): "+counts);
        System.out.println("Repeated legacy references: "+references.values().stream().filter(n->n>1).count());
    }
}
