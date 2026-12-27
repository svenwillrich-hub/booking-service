package de.svenwillrich.booking;

import de.svenwillrich.booking.Resource.Slot;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;

@Service
class BookingService {

    private static final int ATTEMPTS = 5;

    private final BookingRepository repository;
    private final Clock clock;

    BookingService(BookingRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    record Result(Booking booking, boolean created) {}

    List<Slot> freeSlots(long resourceId, LocalDate day) {
        List<Slot> slots = resource(resourceId).slots(day);
        if (slots.isEmpty()) {
            return slots;
        }
        List<Slot> taken = repository.taken(resourceId, slots.getFirst().start(), slots.getLast().end());
        Instant now = clock.instant();
        return slots.stream()
                .filter(s -> s.start().isAfter(now) && taken.stream().noneMatch(s::overlaps))
                .toList();
    }

    /**
     * Books a slot. There is no "is it free?" check first: between such a check and the insert,
     * someone else could book. The database constraint decides, the service translates.
     */
    Result book(long resourceId, Slot slot, String customer, String idempotencyKey) {
        Resource resource = resource(resourceId);
        // A repeated request gets its first answer, even if the slot has started meanwhile.
        var earlier = repository.byKey(idempotencyKey);
        if (earlier.isPresent()) {
            return replay(earlier.get(), resourceId, slot, customer);
        }
        if (!slot.start().isAfter(clock.instant())) {
            throw BookingException.notOffered("The slot is in the past");
        }
        if (!resource.offers(slot)) {
            throw BookingException.notOffered("%s offers slots of %d minutes from %s to %s (%s)".formatted(
                    resource.name(), resource.slotMinutes(), resource.opens(), resource.closes(), resource.zone()));
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return repository.insert(resourceId, slot, customer, idempotencyKey)
                        .map(b -> new Result(b, true))
                        .orElseGet(() -> replay(repository.byKey(idempotencyKey).orElseThrow(),
                                resourceId, slot, customer));
            } catch (DataIntegrityViolationException e) {
                // Two identical requests at once: the slower one may hit the overlap first.
                return repository.byKey(idempotencyKey)
                        .map(b -> replay(b, resourceId, slot, customer))
                        .orElseThrow(BookingException::slotTaken);
            } catch (PessimisticLockingFailureException e) {
                // Concurrent inserts can deadlock while they wait for each other. One may go on.
                if (attempt == ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    Booking cancel(UUID id) {
        return repository.cancel(id).orElseThrow(() -> BookingException.notFound("Booking " + id));
    }

    private Resource resource(long id) {
        return repository.resource(id).orElseThrow(() -> BookingException.notFound("Resource " + id));
    }

    private static Result replay(Booking booking, long resourceId, Slot slot, String customer) {
        if (!booking.isFor(resourceId, slot, customer)) {
            throw BookingException.keyReused();
        }
        return new Result(booking, false);
    }
}
