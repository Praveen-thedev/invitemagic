package com.invitemagic.cinematic;

import java.io.IOException;
import java.nio.file.Path;

interface VideoEncoder {
    VideoDtos.Metadata encode(VideoSnapshot snapshot,Path attempt,Control control) throws IOException;

    interface Control {
        void check();
        void update(VideoDtos.Phase phase,int progress);
    }
}
