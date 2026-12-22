package com.blinkut.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "blinkut")
public class BlinkutProperties {
  private String internalApiKey = "dev-internal-key";
  private String webhookSecret = "whsec_aiopen_r2_test";
  private String webhookUrl = "http://localhost:8082/api/payments/webhook";
  private int delayMs = 400;
  private double failRate = 0;

  public String getInternalApiKey() { return internalApiKey; }
  public void setInternalApiKey(String internalApiKey) { this.internalApiKey = internalApiKey; }
  public String getWebhookSecret() { return webhookSecret; }
  public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }
  public String getWebhookUrl() { return webhookUrl; }
  public void setWebhookUrl(String webhookUrl) { this.webhookUrl = webhookUrl; }
  public int getDelayMs() { return delayMs; }
  public void setDelayMs(int delayMs) { this.delayMs = delayMs; }
  public double getFailRate() { return failRate; }
  public void setFailRate(double failRate) { this.failRate = failRate; }
}
