package com.invitemagic.storage;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

public record AssetKey(String value,String version,AssetKind kind) {
    private static final Pattern KEY=Pattern.compile("invitations/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/card\\.(png|pdf)");
    public static String of(String version,AssetKind kind){return "invitations/"+UUID.fromString(version)+"/card."+kind.extension();}
    public static AssetKey parse(String value)throws IOException {
        if(value==null || value.length()>100)throw new IOException("Invalid asset key");
        var match=KEY.matcher(value);
        if(!match.matches())throw new IOException("Invalid asset key");
        return new AssetKey(value,match.group(1),match.group(2).equals("png")?AssetKind.PNG:AssetKind.PDF);
    }
}
