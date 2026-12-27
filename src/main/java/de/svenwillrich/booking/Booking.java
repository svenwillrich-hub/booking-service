package de.svenwillrich.booking;

import java.time.Instant;
import java.util.UUID;

record Booking(UUID id, long resourceId, Instant start, Instant end, String customer, Status status) {

    enum Status { CONFIRMED, CANCELLED }

    boolean isFor(long resourceId, Resource.Slot slot, String customer) {
        return this.resourceId == resourceId && start.equals(slot.start()) && end.equals(slot.end())
                && this.customer.equals(customer);
    }
}
