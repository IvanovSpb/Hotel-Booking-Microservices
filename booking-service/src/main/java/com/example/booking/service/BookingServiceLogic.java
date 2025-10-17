package com.example.booking.service;

import com.example.booking.dto.BookingRequest;
import com.example.booking.dto.BookingResponse;
import com.example.booking.dto.ConfirmAvailabilityRequest;
import com.example.booking.dto.RoomDto;
import com.example.booking.mapper.BookingMapper;
import com.example.booking.model.Booking;
import com.example.booking.model.BookingStatus;
import com.example.booking.repo.BookingRepository;
import com.example.booking.security.JwtService;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BookingServiceLogic {

  private final BookingRepository bookingRepository;
  private final BookingMapper bookingMapper;
  private final WebClient.Builder webClientBuilder;
  private final JwtService jwtService;

  @Value("${app.http.retries:3}")
  private int retries;

  public List<BookingResponse> listForUser(Authentication auth) {
    Long userId = Long.valueOf(auth.getName()); // см. AuthController — Subject=UserId
    return bookingRepository.findByUserId(userId).stream().map(bookingMapper::toDto).toList();
  }

  public Optional<BookingResponse> getOne(Authentication auth, Long id) {
    Long userId = Long.valueOf(auth.getName());
    return bookingRepository.findById(id)
        .filter(b -> b.getUserId().equals(userId))
        .map(bookingMapper::toDto);
  }

  @Transactional
  public BookingResponse create(Authentication auth, BookingRequest req) {
    Long userId = Long.valueOf(auth.getName());
    String requestId = req.getRequestId() != null ? req.getRequestId() : UUID.randomUUID().toString();

    // Идемпотентность
    Optional<Booking> existing = bookingRepository.findByUserIdAndRequestId(userId, requestId);
    if (existing.isPresent()) {
      return bookingMapper.toDto(existing.get());
    }

    Long roomId = req.getRoomId();
    if (req.isAutoSelect()) {
      roomId = pickRoom(req);
      if (roomId == null) {
        throw new IllegalStateException("No rooms available");
      }
    }

    // 1) Локальная транзакция: создаём PENDING
    Booking booking = Booking.builder()
        .userId(userId)
        .roomId(roomId)
        .startDate(req.getStartDate())
        .endDate(req.getEndDate())
        .status(BookingStatus.PENDING)
        .createdAt(Instant.now())
        .requestId(requestId)
        .build();
    booking = bookingRepository.save(booking);

    boolean confirmed = false;
    try {
      // 2) Подтверждение доступности в Hotel Service (с повторами и таймаутами)
      confirmAvailabilityWithRetry(booking);

      // Успех → CONFIRMED
      booking.setStatus(BookingStatus.CONFIRMED);
      bookingRepository.save(booking);
      confirmed = true;
      return bookingMapper.toDto(booking);
    } catch (Exception e) {
      // Ошибка → CANCELLED + компенсация (release)
      booking.setStatus(BookingStatus.CANCELLED);
      bookingRepository.save(booking);
      if (confirmed) {
        // ничего
      } else {
        tryRelease(booking);
      }
      throw new IllegalStateException("Booking failed: " + e.getMessage());
    }
  }

  @Transactional
  public void cancel(Authentication auth, Long id) {
    Long userId = Long.valueOf(auth.getName());
    Booking b = bookingRepository.findById(id).orElseThrow();
    if (!b.getUserId().equals(userId)) throw new IllegalStateException("Not permitted");
    if (b.getStatus() == BookingStatus.CONFIRMED) {
      // компенсация
      tryRelease(b);
    }
    b.setStatus(BookingStatus.CANCELLED);
    bookingRepository.save(b);
  }

  private Long pickRoom(BookingRequest req) {
    String token = internalServiceToken();
    RoomDto[] rooms = webClientBuilder.build()
        .get()
        .uri("http://hotel-service/api/rooms/recommend?start={s}&end={e}",
            req.getStartDate(), req.getEndDate())
        .headers(h -> h.setBearerAuth(token))
        .retrieve()
        .bodyToMono(RoomDto[].class)
        .block();
    if (rooms == null || rooms.length == 0) return null;
    return rooms[0].getId();
  }

  private void confirmAvailabilityWithRetry(Booking b) {
    String token = internalServiceToken();
    ConfirmAvailabilityRequest body = new ConfirmAvailabilityRequest();
    body.setStartDate(b.getStartDate());
    body.setEndDate(b.getEndDate());
    body.setRequestId(b.getRequestId());
    body.setBookingId(String.valueOf(b.getId()));

    int attempts = Math.max(1, retries);
    long backoff = 200L;
    Exception last = null;
    for (int i = 0; i < attempts; i++) {
      try {
        webClientBuilder.build()
            .post()
            .uri("http://hotel-service/api/rooms/{id}/confirm-availability", b.getRoomId())
            .headers(h -> h.setBearerAuth(token))
            .bodyValue(body)
            .retrieve()
            .toBodilessEntity()
            .block();
        return; // success
      } catch (Exception ex) {
        last = ex;
        try { Thread.sleep(backoff); } catch (InterruptedException ignored) {}
        backoff *= 2;
      }
    }
    throw new IllegalStateException("Confirm availability failed: " + (last != null ? last.getMessage() : ""));
  }

  private void tryRelease(Booking b) {
    try {
      String token = internalServiceToken();
      webClientBuilder.build()
          .post()
          .uri(uriBuilder -> uriBuilder
              .scheme("http")
              .host("hotel-service")
              .path("/api/rooms/{id}/release")
              .queryParam("requestId", b.getRequestId())
              .build(b.getRoomId()))
          .headers(h -> h.setBearerAuth(token))
          .retrieve()
          .toBodilessEntity()
          .block();
    } catch (Exception ignore) {
    }
  }

  private String internalServiceToken() {
    // Роль SERVICE для внутренних вызовов к Hotel Service
    return jwtService.generateToken("booking-service", List.of("SERVICE"), 3600);
  }
}