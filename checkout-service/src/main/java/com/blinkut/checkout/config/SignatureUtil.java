package com.blinkut.checkout.config;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class SignatureUtil {
  private SignatureUtil() {}

  public static String sign(String secret, long timestamp, byte[] body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] payload = (timestamp + "." + new String(body, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
      return HexFormat.of().formatHex(mac.doFinal(payload));
    } catch (Exception ex) {
      throw new IllegalStateException("Could not sign payload", ex);
    }
  }

  public static boolean matches(String secret, String header, byte[] body, int toleranceSeconds) {
    if (header == null || header.isBlank()) {
      return false;
    }
    String timestamp = null;
    String signature = null;
    for (String part : header.split(",")) {
      String[] pair = part.trim().split("=", 2);
      if (pair.length != 2) {
        continue;
      }
      if ("t".equals(pair[0])) {
        timestamp = pair[1];
      }
      if ("v1".equals(pair[0])) {
        signature = pair[1];
      }
    }
    if (timestamp == null || signature == null) {
      return false;
    }
    long t;
    try {
      t = Long.parseLong(timestamp);
    } catch (NumberFormatException ex) {
      return false;
    }
    long now = System.currentTimeMillis() / 1000;
    if (Math.abs(now - t) > toleranceSeconds) {
      return false;
    }
    return sign(secret, t, body).equalsIgnoreCase(signature);
  }
}
