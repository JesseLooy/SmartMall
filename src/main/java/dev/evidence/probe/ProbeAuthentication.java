package dev.evidence.probe;

import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class ProbeAuthentication extends OncePerRequestFilter {
    private final ProbeProperties cfg;
    public ProbeAuthentication(ProbeProperties p){cfg=p;if("live".equals(p.mode())&&(p.token()==null||p.token().startsWith("demo-")||p.token().length()<24))throw new IllegalStateException("Live probe requires PROBE_TOKEN >= 24 characters");if(p.recoveryEnabled()&&(p.approvalToken()==null||p.approvalToken().length()<24||p.approvalToken().equals(p.token())))throw new IllegalStateException("Recovery requires an independent PROBE_RECOVERY_TOKEN >= 24 characters");}
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException {
        {
            if(req.getContentLengthLong()>65536){res.sendError(413);return;}
            String received=Objects.toString(req.getHeader("X-Probe-Token"),"");
            if(!MessageDigest.isEqual(received.getBytes(StandardCharsets.UTF_8),cfg.token().getBytes(StandardCharsets.UTF_8))){res.sendError(401);return;}
            if(req.getRequestURI().equals(req.getContextPath()+"/internal/recovery")) {
                String actionKey=Objects.toString(req.getHeader("X-Probe-Recovery-Token"),"");
                if(cfg.approvalToken()==null||cfg.approvalToken().isBlank()||!MessageDigest.isEqual(actionKey.getBytes(StandardCharsets.UTF_8),cfg.approvalToken().getBytes(StandardCharsets.UTF_8))){res.sendError(403);return;}
            }
        }
        chain.doFilter(req,res);
    }
}
