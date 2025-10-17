package com.example.hotel.dto;

import lombok.Data;

@Data
public class CreateRoomRequest {
  private Long hotelId;
  private String number;
  private boolean available = true;
}