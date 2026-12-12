package com.invitemagic.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {
    @GetMapping("/")
    public String home() {
        return "forward:/index.html";
    }
    // SPA document routes only; personal data still requires the separately secured /api/v1 APIs.
    @GetMapping({"/templates", "/templates/{code}", "/register", "/login", "/dashboard", "/account",
            "/invitations", "/invitations/new", "/invitations/{id}", "/invitations/{id}/edit",
            "/invitations/{id}/guests", "/invitations/{id}/rsvps", "/invitations/{id}/cinematic", "/invitations/{id}/website",
            "/invitations/new/studio", "/invitations/studio/{draft}/{step}", "/i/{token}", "/g/{token}",
            "/checkout/{draft}", "/orders"})
    public String frontend() { return "forward:/index.html"; }
}
