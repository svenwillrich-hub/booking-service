package de.svenwillrich.booking;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/** Reaches the client as an RFC 9457 problem document. */
class BookingException extends ErrorResponseException {

    private BookingException(HttpStatus status, String title, String detail) {
        super(status);
        setTitle(title);
        setDetail(detail);
    }

    static BookingException notFound(String what) {
        return new BookingException(HttpStatus.NOT_FOUND, "Not found", what + " does not exist");
    }

    static BookingException slotTaken() {
        return new BookingException(HttpStatus.CONFLICT, "Slot taken", "Someone else was faster. Pick another slot");
    }

    static BookingException notOffered(String reason) {
        return new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "Slot not offered", reason);
    }

    static BookingException keyReused() {
        return new BookingException(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency key reused",
                "This key belongs to a different booking request");
    }
}
