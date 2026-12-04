package com.retailhigh.security;

import com.retailhigh.entity.UserEntity;
import com.retailhigh.exception.InvalidAccessTokenException;
import com.retailhigh.repository.jpa.UserJpaRepository;
import com.retailhigh.service.auth.AccessTokenClaims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserJpaRepository userJpaRepository;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            UserJpaRepository userJpaRepository,
            RestAuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.jwtService = jwtService;
        this.userJpaRepository = userJpaRepository;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            SecurityContextHolder.clearContext();
            authenticationEntryPoint.commence(
                    request,
                    response,
                    new InsufficientAuthenticationException("Missing bearer token")
            );
            return;
        }

        try {
            AccessTokenClaims claims = jwtService.parseAndValidateAccessToken(token);
            UserEntity user = userJpaRepository.findById(claims.userId())
                    .orElseThrow(() -> new InvalidAccessTokenException("User account no longer exists"));

            if (!user.isActive()) {
                throw new InvalidAccessTokenException("User account is inactive");
            }
            if (user.getTokenVersion() != claims.tokenVersion()) {
                throw new InvalidAccessTokenException("Access token has been revoked");
            }

            AuthenticatedUser principal = new AuthenticatedUser(
                    user.getId(),
                    user.getEmail(),
                    user.getRole(),
                    user.getStoreId(),
                    user.getTokenVersion()
            );

            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))
            );
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);

            filterChain.doFilter(request, response);
        } catch (InvalidAccessTokenException ex) {
            SecurityContextHolder.clearContext();
            authenticationEntryPoint.commence(
                    request,
                    response,
                    new InsufficientAuthenticationException(ex.getMessage(), ex)
            );
        }
    }
}
