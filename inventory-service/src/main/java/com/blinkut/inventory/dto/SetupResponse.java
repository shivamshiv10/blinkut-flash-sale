package com.blinkut.inventory.dto;

import java.util.List;

public class SetupResponse {
  private List<UserTokenResponse> users;

  public SetupResponse() {}

  public SetupResponse(List<UserTokenResponse> users) {
    this.users = users;
  }

  public List<UserTokenResponse> getUsers() {
    return users;
  }

  public void setUsers(List<UserTokenResponse> users) {
    this.users = users;
  }
}
