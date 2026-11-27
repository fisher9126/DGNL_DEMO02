package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.booking.BookingService;
import vn.rikkei.cinemabox.booking.CreateBookingRequest;
import vn.rikkei.cinemabox.common.NotEnoughSeatsException;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Test
    void datVeThanhCong_giamGiaGold() throws Exception {
        int beforeSeats = showtimeRepository.findById(9L).orElseThrow().getAvailableSeats();

        String body = """
                {"customerId": 1, "showtimeId": 9, "quantity": 2}
                """;

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.showtimeId").value(9))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(144000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        int afterSeats = showtimeRepository.findById(9L).orElseThrow().getAvailableSeats();
        assertEquals(beforeSeats - 2, afterSeats);
    }

    @Test
    void thanhToanBiTuChoi_hoanTacDuLieu() throws Exception {
        // Suất 11 giá 130.000, khách 2 (STANDARD) đặt 8 vé -> 1.040.000 > 1.000.000 -> PAYMENT_FAILED
        int beforeSeats = showtimeRepository.findById(11L).orElseThrow().getAvailableSeats();
        long beforeBookings = bookingRepository.count();

        String body = """
                {"customerId": 2, "showtimeId": 11, "quantity": 8}
                """;

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        int afterSeats = showtimeRepository.findById(11L).orElseThrow().getAvailableSeats();
        assertEquals(beforeSeats, afterSeats);
        assertEquals(beforeBookings, bookingRepository.count());
    }

    @Test
    void khongDuGhe_tra409() throws Exception {
        // Suất 10 còn 0 ghế
        String body = """
                {"customerId": 2, "showtimeId": 10, "quantity": 1}
                """;

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));
    }

    @Test
    void huyVe_traLaiGheVaChuyenCancelled() throws Exception {
        int beforeSeats = showtimeRepository.findById(8L).orElseThrow().getAvailableSeats();

        String body = """
                {"customerId": 2, "showtimeId": 8, "quantity": 2}
                """;

        MvcResult res = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        long bookingId = json.get("id").asLong();

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        int afterSeats = showtimeRepository.findById(8L).orElseThrow().getAvailableSeats();
        assertEquals(beforeSeats, afterSeats);

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
    }

    @Test
    void datVeDongThoi_khongBanVuotSoGhe() throws Exception {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 20, 0));
        s.setPrice(50000L);
        s.setAvailableSeats(10);
        s = showtimeRepository.saveAndFlush(s);
        Long showtimeId = s.getId();

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            Callable<String> task = () -> {
                ready.countDown();
                start.await();
                try {
                    var resp = bookingService.create(new CreateBookingRequest(2L, showtimeId, 2));
                    assertNotNull(resp.paymentRef());
                    return "OK";
                } catch (NotEnoughSeatsException e) {
                    return "NOT_ENOUGH";
                }
            };
            futures.add(pool.submit(task));
        }

        ready.await();
        start.countDown();

        int okCount = 0;
        int notEnoughCount = 0;
        for (Future<String> f : futures) {
            String result = f.get();
            if ("OK".equals(result)) {
                okCount++;
            } else if ("NOT_ENOUGH".equals(result)) {
                notEnoughCount++;
            }
        }
        pool.shutdown();

        assertEquals(5, okCount);
        assertEquals(5, notEnoughCount);
        assertEquals(0, showtimeRepository.findById(showtimeId).orElseThrow().getAvailableSeats());
    }
}
