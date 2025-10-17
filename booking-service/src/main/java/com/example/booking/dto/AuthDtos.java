package com.example.booking.dto;

import lombok.Data;

@Data
public class RegisterRequest {
  private String username;
  private String password;
}

@Data
class AuthRequest {
  private String username;
  private String password;
}

@Data
class AuthResponse {
  private String token;

  public AuthResponse(String token) {
    this.token = token;
  }
}