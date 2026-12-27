package de.svenwillrich.booking;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

/** Something that can be booked, with opening hours in its own time zone. */
record Resource(long id, String name, ZoneId zone, LocalTime opens, LocalTime closes, int slotMinutes) {

    /**
     * All slots of a day. Steps in real time from opening to closing, so a day on which the
     * clocks change during opening hours simply has more or fewer slots.
     */
    List<Slot> slots(LocalDate day) {
        Instant open = day.atTime(opens).atZone(zone).toInstant();
        Instant close = day.atTime(closes).atZone(zone).toInstant();
        Duration length = Duration.ofMinutes(slotMinutes);
        return Stream.iterate(new Slot(open, open.plus(length)),
                        s -> !s.end().isAfter(close),
                        s -> new Slot(s.end(), s.end().plus(length)))
                .toList();
    }

    boolean offers(Slot slot) {
        return slots(slot.start().atZone(zone).toLocalDate()).contains(slot);
    }

    record Slot(Instant start, Instant end) {
        boolean overlaps(Slot other) {
            return start.isBefore(other.end) && other.start.isBefore(end);
        }
    }
}
