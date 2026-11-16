package com.invitemagic.storage;

public record StoredAssetPair(String version,AssetMetadata png,AssetMetadata pdf) {
    public StoredAssetPair {
        if(!version.equals(png.version())||!version.equals(pdf.version())||png.kind()!=AssetKind.PNG||pdf.kind()!=AssetKind.PDF)
            throw new IllegalArgumentException("Invalid immutable asset pair");
    }
}
