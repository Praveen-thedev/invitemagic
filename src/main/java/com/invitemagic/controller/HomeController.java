package com.invitemagic.controller;

import com.invitemagic.auth.DocumentSecurityHeaders;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {
    @GetMapping("/")
    public String home(HttpServletResponse response) {
        DocumentSecurityHeaders.writeSpa(response);
        return "forward:/index.html";
    }
    // SPA document routes only; personal data still requires the separately secured /api/v1 APIs.
    @GetMapping({"/templates", "/templates/{code}", "/register", "/login", "/dashboard", "/account",
            "/invitations", "/invitations/new", "/invitations/{id}", "/invitations/{id}/edit",
            "/invitations/{id}/guests", "/invitations/{id}/rsvps", "/invitations/{id}/cinematic", "/invitations/{id}/website",
            "/invitations/new/studio", "/invitations/studio/{draft}/{step}",
            "/checkout/{draft}", "/orders"})
    public String frontend(HttpServletResponse response) {
        DocumentSecurityHeaders.writeSpa(response);
        return "forward:/index.html";
    }

    @GetMapping({"/i/{token}", "/g/{token}"})
    public String guest(HttpServletResponse response) {
        DocumentSecurityHeaders.writeGuest(response);
        return "forward:/index.html";
    }
}
