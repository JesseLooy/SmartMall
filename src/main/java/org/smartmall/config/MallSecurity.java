package org.smartmall.config;

import dev.evidence.probe.ProbeAuthentication;
import dev.evidence.probe.ProbeProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.smartmall.user_service.util.JwtUtil;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Configuration(proxyBeanMethods = false)
public class MallSecurity {
    @Bean
    @Order(1)
    SecurityFilterChain internalApi(HttpSecurity http, ProbeProperties properties) throws Exception {
        return http.securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ProbeAuthentication(properties), AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain storefront(HttpSecurity http, JwtUtil tokens) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerIdentity(tokens), AuthorizationFilter.class)
                .exceptionHandling(errors -> errors.authenticationEntryPoint((req, res, ex) -> unauthorized(res)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/", "/page/**", "/user/**", "/pay/success",
                                "/css/**", "/js/**", "/img/**", "/assets/**", "/mall-file/**",
                                "/favicon.ico", "/ai/chat", "/chat").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/user/login", "/user/login", "/ai/chat",
                                "/pay/notify", "/api/payment/notify").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .build();
    }

    private static void unauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(401);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"message\":\"未登录或登录已失效\",\"data\":null}");
    }

    private static final class BearerIdentity extends OncePerRequestFilter {
        private final JwtUtil tokens;

        BearerIdentity(JwtUtil tokens) {
            this.tokens = tokens;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (authorization != null && authorization.startsWith("Bearer ")) {
                Long id;
                try {
                    id = tokens.getUserId(authorization.substring(7));
                } catch (io.jsonwebtoken.JwtException | IllegalArgumentException ex) {
                    unauthorized(response);
                    return;
                }
                request.setAttribute("user_id", id.toString());
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of()));
            }
            chain.doFilter(request, response);
        }
    }
}
