package com.blinkut.checkout.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "idempotency")
public class IdempotencyRecord {
  @Id
  @Column(name = "idem_key")
  private String idemKey;

  @Column(name = "request_hash", nullable = false)
  private String requestHash;

  @Column(name = "http_status", nullable = false)
  private int httpStatus;

  @Column(name = "response_body", nullable = false)
  private String responseBody;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public String getIdemKey() { return idemKey; }
  public void setIdemKey(String idemKey) { this.idemKey = idemKey; }
  public String getRequestHash() { return requestHash; }
  public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
  public int getHttpStatus() { return httpStatus; }
  public void setHttpStatus(int httpStatus) { this.httpStatus = httpStatus; }
  public String getResponseBody() { return responseBody; }
  public void setResponseBody(String responseBody) { this.responseBody = responseBody; }
  public LocalDateTime getCreatedAt() { return createdAt; }
  public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
