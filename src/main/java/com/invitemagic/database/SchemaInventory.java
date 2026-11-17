package com.invitemagic.database;

import java.sql.*;
import java.util.*;

/** Read-only structure evidence. Excludes history and changing sequence values, never business rows. */
public final class SchemaInventory {
    private SchemaInventory() {}
    public static SortedMap<String,String> snapshot(Connection connection)throws SQLException {
        var tables=new TreeSet<String>();
        try(var query=connection.prepareStatement("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=? AND TABLE_TYPE='BASE TABLE' ORDER BY TABLE_NAME")){
            query.setString(1,connection.getCatalog());try(var rows=query.executeQuery()){while(rows.next())if(!rows.getString(1).equals("flyway_schema_history"))tables.add(rows.getString(1));}
        }
        var result=new TreeMap<String,String>();
        for(String table:tables){
            if(!table.matches("[a-zA-Z0-9_]+"))throw new SQLException("Unsupported identifier in schema inventory");
            try(var query=connection.createStatement();var row=query.executeQuery("SHOW CREATE TABLE `"+table+"`")){
                row.next();result.put(table,row.getString(2).replaceAll(" AUTO_INCREMENT=\\d+","").replaceAll("\\s+"," ").trim());
            }
        }
        return Collections.unmodifiableSortedMap(result);
    }
    public static List<String> differences(Map<String,String> expected,Map<String,String> actual){
        var names=new TreeSet<>(expected.keySet());names.addAll(actual.keySet());var differences=new ArrayList<String>();
        for(String name:names)if(!Objects.equals(expected.get(name),actual.get(name)))differences.add(name+": "+(!expected.containsKey(name)?"UNEXPECTED_TABLE":!actual.containsKey(name)?"MISSING_TABLE":"STRUCTURE_DIFFERS"));
        return List.copyOf(differences);
    }
}
