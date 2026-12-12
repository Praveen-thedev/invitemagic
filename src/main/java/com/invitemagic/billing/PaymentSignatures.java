package com.invitemagic.billing;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class PaymentSignatures {
    private PaymentSignatures() {}

    static boolean matches(String secret,byte[] message,String signature) {
        if(secret==null || secret.isBlank() || signature==null || !signature.matches("[0-9a-fA-F]{64}")) return false;
        return MessageDigest.isEqual(mac(secret,message),HexFormat.of().parseHex(signature));
    }

    static byte[] mac(String secret,byte[] message) {
        try {
            var mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            return mac.doFinal(message);
        } catch(GeneralSecurityException e) {
            throw new IllegalStateException("Payment signature algorithm unavailable");
        }
    }
}

