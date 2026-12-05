package com.invitemagic.cinematic;

final class VideoFailure extends RuntimeException {
    final VideoDtos.Failure code;
    final boolean transientFailure;
    final String scene;

    private VideoFailure(VideoDtos.Failure code, boolean transientFailure, String scene) {
        super(code.name(),null,false,false);
        this.code=code;
        this.transientFailure=transientFailure;
        this.scene=scene;
    }

    static VideoFailure permanent(VideoDtos.Failure code) { return new VideoFailure(code,false,null); }
    static VideoFailure retry(VideoDtos.Failure code) { return new VideoFailure(code,true,null); }
    static VideoFailure overflow(String scene) { return new VideoFailure(VideoDtos.Failure.TEXT_OVERFLOW,false,scene); }
}
