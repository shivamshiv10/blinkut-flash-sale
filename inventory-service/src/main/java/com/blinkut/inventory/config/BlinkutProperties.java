package com.blinkut.inventory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "blinkut")
public class BlinkutProperties {
  private boolean evalEnabled = true;
  private int reservationTtlSeconds = 120;
  private int reserveMaxPerSecond = 30;
  private int reserveMaxInflight = 200;
  private String internalApiKey = "dev-internal-key";

  public boolean isEvalEnabled() {
    return evalEnabled;
  }

  public void setEvalEnabled(boolean evalEnabled) {
    this.evalEnabled = evalEnabled;
  }

  public int getReservationTtlSeconds() {
    return reservationTtlSeconds;
  }

  public void setReservationTtlSeconds(int reservationTtlSeconds) {
    this.reservationTtlSeconds = reservationTtlSeconds;
  }

  public int getReserveMaxPerSecond() {
    return reserveMaxPerSecond;
  }

  public void setReserveMaxPerSecond(int reserveMaxPerSecond) {
    this.reserveMaxPerSecond = reserveMaxPerSecond;
  }

  public int getReserveMaxInflight() {
    return reserveMaxInflight;
  }

  public void setReserveMaxInflight(int reserveMaxInflight) {
    this.reserveMaxInflight = reserveMaxInflight;
  }

  public String getInternalApiKey() {
    return internalApiKey;
  }

  public void setInternalApiKey(String internalApiKey) {
    this.internalApiKey = internalApiKey;
  }
}
