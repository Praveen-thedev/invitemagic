package com.invitemagic.messaging;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

enum MessageTone {
    ROMANTIC, ROYAL, TRADITIONAL, SIMPLE;

    static MessageTone parse(String value) {
        for (var tone : values()) {
            if (tone.name().equals(value)) return tone;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported message tone");
    }
}
