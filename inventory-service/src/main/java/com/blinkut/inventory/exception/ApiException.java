package com.blinkut.inventory.exception;

public class ApiException extends RuntimeException {
  private final int status;
  private final String code;
  private final Integer retryAfterSeconds;
  private final Boolean waitingRoom;
  private final Integer position;

  public ApiException(int status, String code, String message) {
    this(status, code, message, null, null, null);
  }

  public ApiException(int status, String code, String message, Integer retryAfterSeconds) {
    this(status, code, message, retryAfterSeconds, null, null);
  }

  public ApiException(
      int status,
      String code,
      String message,
      Integer retryAfterSeconds,
      Boolean waitingRoom,
      Integer position) {
    super(message);
    this.status = status;
    this.code = code;
    this.retryAfterSeconds = retryAfterSeconds;
    this.waitingRoom = waitingRoom;
    this.position = position;
  }

  public int getStatus() {
    return status;
  }

  public String getCode() {
    return code;
  }

  public Integer getRetryAfterSeconds() {
    return retryAfterSeconds;
  }

  public Boolean getWaitingRoom() {
    return waitingRoom;
  }

  public Integer getPosition() {
    return position;
  }
}
