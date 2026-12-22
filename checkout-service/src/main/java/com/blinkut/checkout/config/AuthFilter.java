package com.blinkut.checkout.config;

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

  public AuthFilter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = request.getRequestURI();
    if (path.startsWith("/actuator") || path.equals("/api/payments/webhook")) {
      chain.doFilter(request, response);
      return;
    }
    if (path.startsWith("/api/")) {
      String header = request.getHeader("Authorization");
      if (header == null || !header.startsWith("Bearer ")) {
        write(response, "Bearer token required");
        return;
      }
      String userId = redis.opsForValue().get("auth:token:" + header.substring("Bearer ".length()).trim());
      if (userId == null) {
        write(response, "Token is invalid");
        return;
      }
      request.setAttribute("userId", userId);
    }
    chain.doFilter(request, response);
  }

  private void write(HttpServletResponse response, String message) throws IOException {
    response.setStatus(401);
    response.setContentType("application/json");
    response.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"message\":\"" + message + "\"}");
  }
}
