package com.invitemagic.storage;

import com.invitemagic.InvitemagicApplication;
import org.springframework.boot.SpringApplication;
import java.util.*;

/** Explicit OS/operator entry point; no HTTP administrative endpoint or automatic maintenance. */
public final class StorageOperations {
    private StorageOperations(){}
    public static void main(String[] args)throws Exception {
        var options=new org.springframework.boot.DefaultApplicationArguments(args);
        String operation=one(options,"storage.operation");
        var boot=new ArrayList<>(Arrays.asList(args));boot.add("--server.port=0");boot.add("--server.address=127.0.0.1");
        try(var context=SpringApplication.run(InvitemagicApplication.class,boot.toArray(String[]::new))){
            switch(operation){
                case "inventory"->System.out.println(context.getBean(StorageInventory.class).scan(Long.parseLong(optional(options,"storage.after-invitation","0")),optional(options,"storage.after-version","")));
                case "retention-dry-run"->System.out.println(context.getBean(StorageRetention.class).dryRun(optional(options,"storage.after-version","")));
                case "migration-dry-run"->System.out.println(context.getBean(StorageMigration.class).dryRun(Long.valueOf(one(options,"storage.invitation"))));
                case "migrate"->System.out.println(context.getBean(StorageMigration.class).apply(Long.valueOf(one(options,"storage.invitation")),one(options,"storage.approval")));
                case "cleanup"->System.out.println(context.getBean(StorageRetention.class).apply(List.of(one(options,"storage.versions").split(",")),one(options,"storage.approval")));
                default->throw new IllegalArgumentException("Unsupported storage operation");
            }
        }
    }
    private static String one(org.springframework.boot.ApplicationArguments args,String name){var values=args.getOptionValues(name);if(values==null||values.size()!=1)throw new IllegalArgumentException("Specify exactly one --"+name);return values.getFirst();}
    private static String optional(org.springframework.boot.ApplicationArguments args,String name,String fallback){return args.containsOption(name)?one(args,name):fallback;}
}
