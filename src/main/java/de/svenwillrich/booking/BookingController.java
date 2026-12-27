package de.svenwillrich.booking;

import de.svenwillrich.booking.Resource.Slot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
class BookingController {

    private final BookingService service;

    BookingController(BookingService service) {
        this.service = service;
    }

    record BookingRequest(@NotNull Instant start, @NotNull Instant end, @NotBlank @Size(max = 200) String customer) {}

    @GetMapping("/resources/{id}/slots")
    List<Slot> slots(@PathVariable long id, @RequestParam LocalDate day) {
        return service.freeSlots(id, day);
    }

    /** 201 for a new booking, 200 if this key was already processed. */
    @PostMapping("/resources/{id}/bookings")
    ResponseEntity<Booking> book(@PathVariable long id, @Valid @RequestBody BookingRequest request,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 200) String key) {
        var result = service.book(id, new Slot(request.start(), request.end()), request.customer(), key);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.booking());
    }

    /** Cancelling twice is fine, the result is the same. */
    @DeleteMapping("/bookings/{id}")
    Booking cancel(@PathVariable UUID id) {
        return service.cancel(id);
    }
}
