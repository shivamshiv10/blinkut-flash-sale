package com.blinkut.checkout.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "blinkut")
public class BlinkutProperties {
  private boolean evalEnabled = true;
  private String internalApiKey = "dev-internal-key";
  private String webhookSecret = "whsec_aiopen_r2_test";
  private int webhookToleranceSeconds = 300;
  private int paymentTimeoutSeconds = 8;
  private String inventoryBaseUrl = "http://localhost:8081";
  private String paymentBaseUrl = "http://localhost:8085";

  public boolean isEvalEnabled() { return evalEnabled; }
  public void setEvalEnabled(boolean evalEnabled) { this.evalEnabled = evalEnabled; }
  public String getInternalApiKey() { return internalApiKey; }
  public void setInternalApiKey(String internalApiKey) { this.internalApiKey = internalApiKey; }
  public String getWebhookSecret() { return webhookSecret; }
  public void setWebhookSecret(String webhookSecret) { this.webhookSecret = webhookSecret; }
  public int getWebhookToleranceSeconds() { return webhookToleranceSeconds; }
  public void setWebhookToleranceSeconds(int webhookToleranceSeconds) { this.webhookToleranceSeconds = webhookToleranceSeconds; }
  public int getPaymentTimeoutSeconds() { return paymentTimeoutSeconds; }
  public void setPaymentTimeoutSeconds(int paymentTimeoutSeconds) { this.paymentTimeoutSeconds = paymentTimeoutSeconds; }
  public String getInventoryBaseUrl() { return inventoryBaseUrl; }
  public void setInventoryBaseUrl(String inventoryBaseUrl) { this.inventoryBaseUrl = inventoryBaseUrl; }
  public String getPaymentBaseUrl() { return paymentBaseUrl; }
  public void setPaymentBaseUrl(String paymentBaseUrl) { this.paymentBaseUrl = paymentBaseUrl; }
}
