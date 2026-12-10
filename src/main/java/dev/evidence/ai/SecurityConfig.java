package dev.evidence.ai;

import org.springframework.core.annotation.Order;

import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.*;
import org.springframework.security.config.http.SessionCreationPolicy;

@Configuration
public class SecurityConfig {
    @Bean UserDetailsService users(AppProperties p) {
        if(!p.demo() && (p.adminPassword().startsWith("demo-") || p.userPassword().startsWith("demo-") || p.operatorPassword().startsWith("demo-") || p.probeToken().startsWith("demo-")))
            throw new IllegalStateException("live 模式必须替换所有演示密码和 PROBE_TOKEN");
        if(!java.util.Set.of("demo","live").contains(p.mode())) throw new IllegalStateException("APP_MODE must be demo/live");
        var encoder = new BCryptPasswordEncoder();
        return new InMemoryUserDetailsManager(
            User.withUsername("admin").password(encoder.encode(p.adminPassword())).roles("ADMIN","OPERATOR","USER").build(),
            User.withUsername("operator").password(encoder.encode(p.operatorPassword())).roles("OPERATOR","USER").build(),
            User.withUsername("customer").password(encoder.encode(p.userPassword())).roles("USER").build());
    }
    @Bean org.springframework.security.crypto.password.PasswordEncoder encoder() { return new BCryptPasswordEncoder(); }
    @Bean
    @Order(2)
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        var csrf = CookieCsrfTokenRepository.withHttpOnlyFalse();
        http.securityMatcher("/evidence/**", "/mcp", "/mcp/**", "/actuator/**", "/ai/diagnosis", "/ai/show", "/ai/show2",
                "/test/**", "/api/seckill/create-random", "/seckill/create-random")
            .sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Basic authenticates on every stateless request. There is no session login to rotate
            // the token for; otherwise an intervening GET invalidates the SPA's CSRF token.
            .csrf(c->c.csrfTokenRepository(csrf).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                .sessionAuthenticationStrategy(new org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy()))
            .authorizeHttpRequests(a->a
                .requestMatchers("/evidence/index.html","/evidence/app.js","/evidence/style.css","/actuator/health","/error").permitAll()
                .requestMatchers("/evidence/ai/fault/**","/evidence/ai/evaluation/**","/actuator/**",
                        "/api/seckill/create-random","/seckill/create-random").hasRole("ADMIN")
                .requestMatchers("/evidence/ai/diagnosis/**","/evidence/ai/trace/**","/evidence/ai/recovery/**","/ai/diagnosis","/ai/show","/ai/show2","/test/**","/mcp","/mcp/**").hasAnyRole("ADMIN","OPERATOR")
                .anyRequest().authenticated())
            .httpBasic(b->{});
        return http.build();
    }
}
