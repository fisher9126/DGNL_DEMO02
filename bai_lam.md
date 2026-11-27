# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/showtimes/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Dùng pessimistic lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)` trên `ShowtimeRepository.findByIdForUpdate`) kết hợp `@Transactional` trong `BookingService.create`. Khi nhiều request cùng đặt một suất chiếu, H2 sẽ khoá theo dòng (`SELECT ... FOR UPDATE`), các giao dịch đến sau chờ giao dịch trước commit/rollback xong mới đọc `available_seats` mới nhất. Đồng thời thêm `CHECK (available_seats >= 0)` trong `schema.sql` làm lớp bảo vệ ở CSDL. Đã kiểm chứng bằng test đồng thời `datVeDongThoi_khongBanVuotSoGhe` (10 luồng cùng đặt 2 vé trên suất còn 10 ghế: đúng 5 luồng thành công, 5 luồng nhận `NotEnoughSeatsException`, ghế còn lại bằng 0).

### Cách bạn hoàn tác khi thanh toán lỗi

Đặt toàn bộ logic đặt vé trong `@Transactional` của `BookingService.create`. Khi `PaymentGateway.charge` ném `PaymentFailedException` (là `RuntimeException`), Spring tự động rollback transaction nên `available_seats` giữ nguyên và không có bản ghi `Booking` nào được lưu; `GlobalExceptionHandler` bắt `PaymentFailedException` để trả về HTTP 402 `PAYMENT_FAILED`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `BookingTest`:
- `datVeThanhCong_giamGiaGold`: đặt vé hợp lệ cho khách GOLD, kiểm tra giảm giá 10%, trạng thái `CONFIRMED`, có `paymentRef` và trừ đúng `available_seats`.
- `thanhToanBiTuChoi_hoanTacDuLieu`: đặt vé vượt hạn mức 1.000.000đ, kiểm tra trả 402 `PAYMENT_FAILED`, số ghế và số lượng booking không đổi.
- `khongDuGhe_tra409`: đặt vé vào suất hết ghế, kiểm tra trả 409 `NOT_ENOUGH_SEATS`.
- `huyVe_traLaiGheVaChuyenCancelled`: tạo vé rồi huỷ qua `/api/bookings/{id}/cancel`, kiểm tra trạng thái `CANCELLED`, trả lại ghế, và huỷ lần 2 trả 409 `INVALID_STATE`.
- `datVeDongThoi_khongBanVuotSoGhe`: 10 luồng đặt đồng thời vào suất 10 ghế (mỗi luồng 2 vé), kiểm tra không bán vượt số ghế.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách chống bán vượt ghế khi nhiều người đặt cùng lúc trên H2 | Dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên `ShowtimeRepository` kết hợp `@Transactional` | Giữ vì khoá theo dòng đơn giản, không làm kẹt suất chiếu khác; đã kiểm chứng bằng test `datVeDongThoi_khongBanVuotSoGhe` với 10 luồng |
| 2 | Cách hoàn tác khi `FakePaymentGateway` ném `PaymentFailedException` | Dùng `@Transactional` mặc định rollback với `RuntimeException` và bắt lỗi ở `GlobalExceptionHandler` | Giữ vì `PaymentFailedException` kế thừa `RuntimeException`; đã kiểm chứng bằng test `thanhToanBiTuChoi_hoanTacDuLieu` |
| 3 | Viết test đồng thời bằng JUnit 5 | Dùng `ExecutorService` và `CountDownLatch` để các luồng gọi đồng thời | Giữ và chỉnh lại dùng suất chiếu riêng có 10 ghế, giá 50.000đ để không đụng dữ liệu mẫu và không vượt hạn mức thanh toán |
