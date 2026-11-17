package com.invitemagic.database;

import java.nio.file.*;
import java.sql.*;
import java.util.UUID;

/** Fail-closed guard before every test that can execute DDL. Never accepts the ordinary datasource. */
public final class DisposableMysql {
    private DisposableMysql(){}
    public static void verify(Connection c)throws Exception {
        if(!c.getMetaData().getURL().matches("jdbc:mysql://127\\.0\\.0\\.1:13307/invite_task[345]_[a-z0-9_]+(?:\\?.*)?"))throw new IllegalStateException("DDL requires an isolated task test schema on 13307");
        Path expected=Path.of(Files.readString(Path.of("target/task3-mysql-path.txt")).trim()).toRealPath();
        if(!expected.startsWith(Path.of("target").toRealPath()))throw new IllegalStateException("Disposable datadir must be inside target");
        try(var q=c.createStatement();var r=q.executeQuery("SELECT @@datadir")){r.next();if(!Path.of(r.getString(1)).toRealPath().equals(expected))throw new IllegalStateException("Wrong MySQL instance");}
    }
    public static String create(String kind)throws Exception {
        String source=System.getProperty("spring.datasource.url","");
        if(!source.startsWith("jdbc:mysql://127.0.0.1:13307/invite_task"))throw new IllegalStateException("Explicit disposable datasource is required");
        String user=System.getProperty("spring.datasource.username"),password=System.getProperty("spring.datasource.password");
        try(var c=DriverManager.getConnection(source,user,password)){
            verify(c);String schema="invite_task5_"+kind+"_"+UUID.randomUUID().toString().replace("-","");
            try(var q=c.createStatement()){q.execute("CREATE DATABASE `"+schema+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");}
            return "jdbc:mysql://127.0.0.1:13307/"+schema+"?serverTimezone=UTC";
        }
    }
}
