package com.invitemagic.storage;

import java.io.*;
import java.nio.file.Path;
import java.util.UUID;

/** Storage is not authorization. Only authorized application services may select keys for download. */
public interface InvitationAssetStore {
    AssetMetadata putImmutable(String key,Path verifiedSource,AssetKind kind)throws IOException;
    InputStream open(String key)throws IOException;
    default InputStream open(String key,AssetMetadata expected)throws IOException {
        if(!stat(key).equals(expected))throw new IOException("Asset metadata mismatch");
        return open(key);
    }
    AssetMetadata stat(String key)throws IOException;
    void putPhoto(UUID id, byte[] jpeg) throws IOException;
    byte[] readPhoto(UUID id) throws IOException;
    void removePhoto(UUID id) throws IOException;
    default boolean exists(String key)throws IOException {
        try{stat(key);return true;}catch(java.nio.file.NoSuchFileException missing){return false;}
    }
}
