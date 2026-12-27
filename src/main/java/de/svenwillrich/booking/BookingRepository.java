package de.svenwillrich.booking;

import de.svenwillrich.booking.Resource.Slot;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class BookingRepository {

    private static final String COLUMNS =
            "id, resource_id, lower(during) AS starts, upper(during) AS ends, customer, status";

    private final JdbcClient jdbc;

    BookingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Resource> resource(long id) {
        return jdbc.sql("SELECT * FROM resource WHERE id = ?").param(id)
                .query((rs, row) -> new Resource(rs.getLong("id"), rs.getString("name"),
                        ZoneId.of(rs.getString("zone")), rs.getObject("opens", LocalTime.class),
                        rs.getObject("closes", LocalTime.class), rs.getInt("slot_minutes")))
                .optional();
    }

    List<Slot> taken(long resourceId, Instant from, Instant to) {
        return jdbc.sql("""
                        SELECT lower(during) AS starts, upper(during) AS ends FROM booking
                        WHERE resource_id = ? AND status = 'CONFIRMED' AND during && tstzrange(?, ?)""")
                .params(resourceId, utc(from), utc(to))
                .query((rs, row) -> new Slot(instant(rs, "starts"), instant(rs, "ends")))
                .list();
    }

    /** Empty if the idempotency key is already in use. Throws if the slot is taken. */
    Optional<Booking> insert(long resourceId, Slot slot, String customer, String idempotencyKey) {
        return jdbc.sql("""
                        INSERT INTO booking (resource_id, during, customer, idempotency_key)
                        VALUES (?, tstzrange(?, ?), ?, ?)
                        ON CONFLICT (idempotency_key) DO NOTHING
                        RETURNING\s""" + COLUMNS)
                .params(resourceId, utc(slot.start()), utc(slot.end()), customer, idempotencyKey)
                .query(BookingRepository::booking)
                .optional();
    }

    Optional<Booking> byKey(String idempotencyKey) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM booking WHERE idempotency_key = ?")
                .param(idempotencyKey).query(BookingRepository::booking).optional();
    }

    Optional<Booking> cancel(UUID id) {
        return jdbc.sql("UPDATE booking SET status = 'CANCELLED' WHERE id = ? RETURNING " + COLUMNS)
                .param(id).query(BookingRepository::booking).optional();
    }

    private static Booking booking(ResultSet rs, int row) throws SQLException {
        return new Booking(rs.getObject("id", UUID.class), rs.getLong("resource_id"), instant(rs, "starts"),
                instant(rs, "ends"), rs.getString("customer"), Booking.Status.valueOf(rs.getString("status")));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
