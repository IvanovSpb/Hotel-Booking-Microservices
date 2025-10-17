package com.example.booking.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class ConfirmAvailabilityRequest {
  private LocalDate startDate;
  private LocalDate endDate;
  private String requestId;
  private String bookingId;
}

@Data
class RoomDto {
  private Long id;
  private Long hotelId;
  private String number;
  private boolean available;
  private long timesBooked;
}