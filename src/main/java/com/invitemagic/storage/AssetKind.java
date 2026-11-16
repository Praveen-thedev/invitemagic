package com.invitemagic.storage;

public enum AssetKind {
    PNG("image/png","png"), PDF("application/pdf","pdf");
    private final String contentType,extension;
    AssetKind(String contentType,String extension){this.contentType=contentType;this.extension=extension;}
    public String contentType(){return contentType;}
    public String extension(){return extension;}
}
