package com.blinkut.inventory.exception;

import com.blinkut.inventory.dto.ErrorResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
  @ExceptionHandler(ApiException.class)
  public ResponseEntity<ErrorResponse> handle(ApiException ex) {
    ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.getStatus());
    if (ex.getRetryAfterSeconds() != null) {
      builder.header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()));
    }
    return builder.body(new ErrorResponse(ex.getCode(), ex.getMessage()));
  }
}
