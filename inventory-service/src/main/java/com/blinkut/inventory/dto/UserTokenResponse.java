package com.blinkut.inventory.dto;

public class UserTokenResponse {
  private String id;
  private String token;

  public UserTokenResponse() {}

  public UserTokenResponse(String id, String token) {
    this.id = id;
    this.token = token;
  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getToken() {
    return token;
  }

  public void setToken(String token) {
    this.token = token;
  }
}
