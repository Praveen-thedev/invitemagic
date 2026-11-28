package com.invitemagic.validation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class BoundedRequestBody {
    private BoundedRequestBody() {}

    public static HttpInputMessage read(HttpInputMessage input, int limit, String tooLarge) throws IOException {
        if (input.getHeaders().getContentLength() > limit) throw invalid(tooLarge);
        byte[] bytes = input.getBody().readNBytes(limit + 1);
        if (bytes.length > limit) throw invalid(tooLarge);
        return new HttpInputMessage() {
            @Override public HttpHeaders getHeaders() { return input.getHeaders(); }
            @Override public InputStream getBody() { return new ByteArrayInputStream(bytes); }
        };
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,reason);
    }
}
