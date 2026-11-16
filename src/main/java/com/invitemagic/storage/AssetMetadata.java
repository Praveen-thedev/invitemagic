package com.invitemagic.storage;

public record AssetMetadata(String key,String version,AssetKind kind,long length,String sha256) {
    public String contentType(){return kind.contentType();}
}
