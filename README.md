# Hotel Booking Microservices (Gateway + Booking + Hotel + Eureka)

Минимальная система из 4 сервисов на Spring Boot 3.5.x и Spring Cloud:
- API Gateway (Spring Cloud Gateway)
- Booking Service (регистрация/логин JWT, CRUD бронирований, двухшаговая согласованность)
- Hotel Management Service (CRUD отелей/номеров, рекомендации, подтверждение/компенсация)
- Eureka Server (service discovery)
- БД H2 in-memory

JWT: HS256, общий секрет через `JWT_SECRET` (по умолчанию встроен).

## Версии и требования

- Java 17+
- Maven 3.9+
- Spring Boot 3.5.x
- Spring Cloud 2025.x
- H2, Spring Data JPA, Spring Security, Resource Server, MapStruct, Lombok

## Структура модулей

- `eureka-server` — порт 8761
- `api-gateway` — порт 8080
- `hotel-service` — порт 8082
- `booking-service` — порт 8081

## Сборка и запуск

1. Склонировать/скопировать проект и выполнить:
   ```
   mvn clean install
   ```
2. В 4-х терминалах запустить:
   ```
   mvn -pl eureka-server spring-boot:run
   mvn -pl hotel-service spring-boot:run
   mvn -pl booking-service spring-boot:run
   mvn -pl api-gateway spring-boot:run
   ```
3. (Опционально) Переопределить секрет:
   ```
   export JWT_SECRET="your-very-strong-secret-at-least-32-bytes"
   ```

## Безопасность и роли

- Все сервисы — Resource Server, проверяют JWT локально по общему секрету.
- Роли: `USER`, `ADMIN`, внутренние вызовы — роль `SERVICE`.
- Gateway просто маршрутизирует, внутренние эндпойнты Hotel Service через Gateway не публикуются.

## Маршрутизация через Gateway

- `/api/booking/**`, `/api/bookings/**`, `/api/user/**` → Booking Service
- `/api/hotels`, `/api/hotels/**`, `/api/rooms`, `/api/rooms/`, `/api/rooms/recommend` → Hotel Service
- Внутренние эндпойнты Hotel Service `/api/rooms/{id}/confirm-availability` и `/api/rooms/{id}/release` через Gateway не пробрасываются (вызываются Booking Service напрямую по сервисному имени).

## Таблицы БД

Booking Service (H2):
- `users(id, username, password, role)`
- `bookings(id, user_id, room_id, start_date, end_date, status, created_at, requestId)`

Hotel Service (H2):
- `hotels(id, name, address)`
- `rooms(id, hotel_id, number, available, times_booked)`
- `room_locks(id, room_id, start_date, end_date, requestId, bookingId, status)`

Примечание: поле `available` — операционная доступность. Занятость по датам реализуется через временные блокировки (`room_locks`) на шаге согласованности.

## Сквозная корреляция и идемпотентность

- В каждом бронировании используется `requestId` (если не передан — генерируется).
- Идемпотентность сохраняется в обоих сервисах по `requestId`.
- Логика подтверждения — 2 шага:
  1) Локальная транзакция в Booking: создать `PENDING`.
  2) Удалённый вызов Hotel `/api/rooms/{id}/confirm-availability`.
     - Успех → `CONFIRMED`.
     - Ошибка/таймаут → `CANCELLED` + компенсация `POST /api/rooms/{id}/release`.

## Таймауты и повторы

- WebClient с таймаутом ~2 сек, простые повторные попытки: 3 раза с backoff 200/400/800 мс.
- Повторная доставка не создаёт дубликаты за счёт `requestId`.

## Примеры запросов (curl)

1) Регистрация пользователя (возвращает JWT):
```
curl -X POST http://localhost:8080/api/user/register \
  -H "Content-Type: application/json" \
  -d '{"username":"u1","password":"p1"}'
```

2) Авторизация:
```
curl -X POST http://localhost:8080/api/user/auth \
  -H "Content-Type: application/json" \
  -d '{"username":"u1","password":"p1"}'
```

3) Создание отеля и номера (нужен токен ADMIN — создайте админа через AdminUserController или напрямую в БД):
```
# предположим TOKEN_ADMIN — JWT с ролью ADMIN
curl -X POST http://localhost:8080/api/hotels \
  -H "Authorization: Bearer TOKEN_ADMIN" \
  -H "Content-Type: application/json" \
  -d '{"name":"Hotel A","address":"Main St"}'

curl -X POST http://localhost:8080/api/rooms \
  -H "Authorization: Bearer TOKEN_ADMIN" \
  -H "Content-Type: application/json" \
  -d '{"hotelId":1,"number":"101","available":true}'
```

4) Просмотр доступных/рекомендованных номеров:
```
curl "http://localhost:8080/api/rooms?start=2025-11-01&end=2025-11-05" \
  -H "Authorization: Bearer TOKEN_USER"

curl "http://localhost:8080/api/rooms/recommend?start=2025-11-01&end=2025-11-05" \
  -H "Authorization: Bearer TOKEN_USER"
```

5) Создание бронирования (автоподбор):
```
curl -X POST http://localhost:8080/api/booking \
  -H "Authorization: Bearer TOKEN_USER" \
  -H "Content-Type: application/json" \
  -d '{"autoSelect":true,"startDate":"2025-11-01","endDate":"2025-11-05","requestId":"any-unique-string"}'
```

6) История и отмена:
```
curl -H "Authorization: Bearer TOKEN_USER" http://localhost:8080/api/bookings
curl -X DELETE -H "Authorization: Bearer TOKEN_USER" http://localhost:8080/api/booking/1
```

## Права доступа

- USER: операции бронирования, чтение сущностей.
- ADMIN: CRUD пользователей и гостиничных сущностей.
- SERVICE: только внутренние эндпойнты подтверждения/компенсации в Hotel Service.

## Замечания

- Для простоты Booking генерирует сервисный JWT с ролью `SERVICE` для вызовов в Hotel.
- В Hotel используется счётчик `times_booked` для равномерной загрузки — инкремент на подтверждении и обратная компенсация на release (идемпотентно).
- Можно включить H2 консоль:
  - Booking: http://localhost:8081/h2-console
  - Hotel: http://localhost:8082/h2-console
  - JDBC URL: `jdbc:h2:mem:booking` / `jdbc:h2:mem:hotel`
