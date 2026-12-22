package com.blinkut.catalog.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "blinkut")
public class BlinkutProperties {
  private boolean evalEnabled = true;

  public boolean isEvalEnabled() { return evalEnabled; }
  public void setEvalEnabled(boolean evalEnabled) { this.evalEnabled = evalEnabled; }
}
