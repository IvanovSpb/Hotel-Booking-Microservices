package com.example.hotel.repo;

import com.example.hotel.model.Room;
import com.example.hotel.model.RoomLock;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RoomLockRepository extends JpaRepository<RoomLock, Long> {

  Optional<RoomLock> findByRequestId(String requestId);

  List<RoomLock> findByRoomAndStatus(Room room, RoomLock.Status status);

  List<RoomLock> findByRoomAndStatusAndEndDateGreaterThanEqualAndStartDateLessThanEqual(
      Room room, RoomLock.Status status, LocalDate start, LocalDate end);

  Optional<RoomLock> findFirstByBookingIdAndStatus(String bookingId, RoomLock.Status status);
}