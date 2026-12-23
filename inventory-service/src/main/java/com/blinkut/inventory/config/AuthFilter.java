package com.blinkut.inventory.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(1)
public class AuthFilter extends OncePerRequestFilter {
  private final StringRedisTemplate redis;
  private final BlinkutProperties properties;

  public AuthFilter(StringRedisTemplate redis, BlinkutProperties properties) {
    this.redis = redis;
    this.properties = properties;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = request.getRequestURI();
    if (path.startsWith("/actuator") || path.equals("/api/eval/setup") || path.equals("/api/eval/config")) {
      chain.doFilter(request, response);
      return;
    }
    if (path.startsWith("/internal/")) {
      String key = request.getHeader("X-Internal-Key");
      if (!properties.getInternalApiKey().equals(key)) {
        write(response, 401, "UNAUTHORIZED", "Internal key missing or invalid");
        return;
      }
      chain.doFilter(request, response);
      return;
    }
    if (path.startsWith("/api/")) {
      String header = request.getHeader("Authorization");
      if (header == null || !header.startsWith("Bearer ")) {
        write(response, 401, "UNAUTHORIZED", "Bearer token required");
        return;
      }
      String token = header.substring("Bearer ".length()).trim();
      String userId = redis.opsForValue().get("auth:token:" + token);
      if (userId == null) {
        write(response, 401, "UNAUTHORIZED", "Token is invalid");
        return;
      }
      request.setAttribute("userId", userId);
    }
    chain.doFilter(request, response);
  }

  private void write(HttpServletResponse response, int status, String code, String message) throws IOException {
    response.setStatus(status);
    response.setContentType("application/json");
    response.getWriter().write("{\"error\":\"" + code + "\",\"message\":\"" + message + "\"}");
  }
}
