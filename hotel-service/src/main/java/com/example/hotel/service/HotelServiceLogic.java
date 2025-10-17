package com.example.hotel.service;

import com.example.hotel.dto.ConfirmAvailabilityRequest;
import com.example.hotel.dto.CreateHotelRequest;
import com.example.hotel.dto.CreateRoomRequest;
import com.example.hotel.model.Hotel;
import com.example.hotel.model.Room;
import com.example.hotel.model.RoomLock;
import com.example.hotel.repo.HotelRepository;
import com.example.hotel.repo.RoomLockRepository;
import com.example.hotel.repo.RoomRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HotelServiceLogic {

  private final HotelRepository hotelRepository;
  private final RoomRepository roomRepository;
  private final RoomLockRepository lockRepository;

  public Hotel addHotel(CreateHotelRequest r) {
    Hotel h = Hotel.builder().name(r.getName()).address(r.getAddress()).build();
    return hotelRepository.save(h);
  }

  public Room addRoom(CreateRoomRequest r) {
    Hotel h = hotelRepository.findById(r.getHotelId()).orElseThrow();
    Room room = Room.builder()
        .hotel(h)
        .number(r.getNumber())
        .available(r.isAvailable())
        .timesBooked(0)
        .build();
    return roomRepository.save(room);
  }

  public List<Hotel> listHotels() {
    return hotelRepository.findAll();
  }

  public List<Room> listFreeRooms(LocalDate start, LocalDate end) {
    List<Room> all = roomRepository.findAll();
    return all.stream()
        .filter(Room::isAvailable)
        .filter(r -> isFree(r, start, end))
        .toList();
  }

  public List<Room> recommendRooms(LocalDate start, LocalDate end) {
    return listFreeRooms(start, end).stream()
        .sorted(Comparator.comparingLong(Room::getTimesBooked).thenComparing(Room::getId))
        .toList();
  }

  private boolean isFree(Room room, LocalDate start, LocalDate end) {
    // Свободен, если нет активных блокировок, пересекающих диапазон
    return lockRepository
        .findByRoomAndStatusAndEndDateGreaterThanEqualAndStartDateLessThanEqual(
            room, RoomLock.Status.LOCKED, start, end
        ).isEmpty();
  }

  @Transactional
  public void confirmAvailability(Long roomId, ConfirmAvailabilityRequest req) {
    Room room = roomRepository.findById(roomId).orElseThrow();
    if (!room.isAvailable()) throw new IllegalStateException("Room unavailable");

    // Идемпотентность по requestId
    RoomLock existing = lockRepository.findByRequestId(req.getRequestId()).orElse(null);
    if (existing != null) return;

    // Проверка пересечений
    boolean free = isFree(room, req.getStartDate(), req.getEndDate());
    if (!free) throw new IllegalStateException("Room busy for dates");

    RoomLock lock = RoomLock.builder()
        .room(room)
        .startDate(req.getStartDate())
        .endDate(req.getEndDate())
        .requestId(req.getRequestId())
        .bookingId(req.getBookingId())
        .status(RoomLock.Status.LOCKED)
        .build();
    lockRepository.save(lock);

    // Увеличить счетчик бронирований для равномерной загрузки
    room.setTimesBooked(room.getTimesBooked() + 1);
    roomRepository.save(room);
  }

  @Transactional
  public void releaseLock(Long roomId, String requestId, String bookingId) {
    Room room = roomRepository.findById(roomId).orElseThrow();

    RoomLock lock = null;
    if (requestId != null) {
      lock = lockRepository.findByRequestId(requestId).orElse(null);
    }
    if (lock == null && bookingId != null) {
      lock = lockRepository.findFirstByBookingIdAndStatus(bookingId, RoomLock.Status.LOCKED).orElse(null);
    }
    if (lock == null) return; // идемпотентность

    if (lock.getStatus() == RoomLock.Status.LOCKED) {
      lock.setStatus(RoomLock.Status.RELEASED);
      lockRepository.save(lock);
      // компенсируем счетчик
      if (room.getTimesBooked() > 0) {
        room.setTimesBooked(room.getTimesBooked() - 1);
        roomRepository.save(room);
      }
    }
  }
}