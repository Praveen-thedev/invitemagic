package com.invitemagic.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.header.HeaderWriter;

public final class DocumentSecurityHeaders implements HeaderWriter {
    private static final String CSP = "Content-Security-Policy";
    private static final String RESTRICTIONS =
            "object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'";
    private static final String APP_POLICY = "default-src 'none'; "
            + "script-src 'self' https://checkout.razorpay.com; style-src 'self'; "
            + "img-src 'self' data: blob:; media-src 'self' blob:; font-src 'self'; "
            + "connect-src 'self' https://api.razorpay.com https://checkout.razorpay.com; "
            + "frame-src blob: https://api.razorpay.com https://checkout.razorpay.com; " + RESTRICTIONS;
    private static final String GUEST_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' blob:; font-src 'self'; connect-src 'self'; frame-src blob:; " + RESTRICTIONS;
    static final String WEDDING_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' blob:; media-src 'self'; font-src 'self'; connect-src 'self'; " + RESTRICTIONS;

    @Override
    public void writeHeaders(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=(), usb=()");
        if ((request.getContextPath() + "/index.html").equals(request.getRequestURI()) && !response.containsHeader(CSP)) {
            writeSpa(response);
        }
    }

    public static void writeSpa(HttpServletResponse response) {
        response.setHeader(CSP, APP_POLICY);
    }

    public static void writeGuest(HttpServletResponse response) {
        response.setHeader(CSP, GUEST_POLICY);
        response.setHeader("X-Robots-Tag", "noindex, nofollow");
    }
}
