package com.tomato.live.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {

    @GetMapping({
            "/restaurant", "/restaurant/**",
            "/customer", "/customer/**",
            "/rider", "/rider/**",
            "/admin", "/admin/**",
            "/login", "/register"
    })
    public String forwardToApplication() {
        return "forward:/index.html";
    }
}
