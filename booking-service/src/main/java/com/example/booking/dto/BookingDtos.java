package com.example.booking.dto;

import lombok.Data;
import lombok.Builder;

import java.time.LocalDate;

@Data
public class BookingRequest {
  private Long roomId;          // игнорируется, если autoSelect = true
  private boolean autoSelect;   // true => запрос рекомендуемых комнат
  private LocalDate startDate;
  private LocalDate endDate;
  private String requestId;     // если не задан, сгенерируем
}

@Data
@Builder
class BookingResponse {
  private Long id;
  private Long roomId;
  private String status;
  private String requestId;
}