package com.link.comparar.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!(handler instanceof org.springframework.web.method.HandlerMethod method)) return true;
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "same-origin");
        response.setHeader("Content-Security-Policy", "frame-ancestors 'none'; base-uri 'self'; form-action 'self'");
        String path = org.springframework.web.util.ServletRequestPathUtils.getCachedPathValue(request);
        if (path.equals("/error")) return true;
        if (!request.getMethod().equals("GET") && !request.getMethod().equals("HEAD")
                && "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            response.setStatus(403);
            return false;
        }
        if (method.getBean() instanceof com.link.comparar.controller.AccessController) return true;
        var session = request.getSession(false);
        boolean admin = session != null && Boolean.TRUE.equals(session.getAttribute("historicoAutenticado"));
        if (admin) return true;
        boolean tutor = session != null && session.getAttribute("panelTeam") != null;
        // Both panel controllers validate the current team and credential version per request.
        if (method.getBean() instanceof com.link.comparar.controller.PanelController
                || method.getBean() instanceof com.link.comparar.controller.PanelPages) {
            if (!tutor) response.setStatus(401);
            return tutor;
        }
        if (tutor && method.getMethod().getName().equals("panelPage")) return true;
        if ((!tutor && path.equals("/historico/informe-tutora")) || request.getMethod().equals("GET") && (path.equals("/") || path.equals("/panel")
                || !tutor && path.startsWith("/historico") && !path.contains("/api/") && !path.contains("/descargar"))) {
            response.sendRedirect(tutor ? "/panel" : "/login");
        } else response.setStatus(tutor ? 403 : 401);
        return false;
    }
}
