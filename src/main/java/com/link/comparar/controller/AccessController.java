package com.link.comparar.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import java.security.*;
import java.util.Map;
import static java.nio.charset.StandardCharsets.UTF_8;

@Controller
public class AccessController {
    private final PanelController panel;
    // Limitar intentos por origen y usuario sin retener contraseñas.
    private record Attempts(long started,int count){}
    private final java.util.LinkedHashMap<String,Attempts> attempts=new java.util.LinkedHashMap<>();
    private synchronized boolean reserve(String key){
        long now=System.nanoTime();
        Attempts previous=attempts.get(key);
        if(previous==null || now-previous.started()>=60_000_000_000L){
            if(attempts.size()>=4096)attempts.remove(attempts.keySet().iterator().next());
            attempts.put(key,new Attempts(now,1));
            return true;
        }
        if(previous.count()>=8)return false;
        attempts.put(key,new Attempts(previous.started(),previous.count()+1));
        return true;
    }
    private synchronized void clear(String key){attempts.remove(key);}

    private final String password;

    public AccessController(PanelController panel, @Value("${IMPERIUM_ADMIN_PASSWORD:}") String password) {
        this.panel = panel;
        this.password = password;
    }

    @GetMapping({"/login", "/historico/login"})
    public String login(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            if (PanelController.admin(session)) return "redirect:/";
            if (session.getAttribute("panelTeam") != null) {
                try {
                    panel.scope(session);
                    return "redirect:/panel";
                } catch (org.springframework.web.server.ResponseStatusException expired) {
                    session.invalidate();
                }
            }
        }
        return "historico-login";
    }

    @PostMapping("/login")
    public String authenticate(@RequestParam String username, @RequestParam String password,
                               HttpServletRequest request) throws GeneralSecurityException {
        if(username.length()>128 || password.length()>1024)return "redirect:/login?error";
        String key=request.getRemoteAddr()+"/"+username.trim().toLowerCase(java.util.Locale.ROOT);
        if(!reserve(key))return "redirect:/login?wait";
        var old = request.getSession(false);
        if (old != null) old.invalidate();
        String name = username.trim();
        if ("admin".equalsIgnoreCase(name)) {
            if (!this.password.isBlank() && MessageDigest.isEqual(this.password.getBytes(UTF_8),password.getBytes(UTF_8))) {
                clear(key);
                request.getSession().setAttribute("historicoAutenticado", true);
                return "redirect:/";
            }
        } else {
            try {
                panel.login(Map.of("team",name,"pass",password), request.getSession());
                clear(key);
                return "redirect:/panel";
            } catch (IllegalArgumentException invalid) {
                request.getSession().invalidate();
            }
        }
        return "redirect:/login?error";
    }

    @GetMapping("/historico/logout")
    public String logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        return "redirect:/login";
    }
}
