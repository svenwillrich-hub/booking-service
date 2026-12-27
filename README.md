# Booking Service

[![CI](https://github.com/svenwillrich-hub/booking-service/actions/workflows/ci.yml/badge.svg)](https://github.com/svenwillrich-hub/booking-service/actions/workflows/ci.yml)

A small appointment API that never double-books, no matter how many people click at the same moment or how many instances are running. Java 21, Spring Boot 4, PostgreSQL.

## The problem

The obvious code asks "is the slot free?" and then inserts. Between the two steps somebody else can do the same. It works in every demo and fails on the first busy day.

Here the database decides. An exclusion constraint makes overlapping confirmed bookings impossible:

```sql
CONSTRAINT no_double_booking EXCLUDE USING gist (resource_id WITH =, during WITH &&)
    WHERE (status = 'CONFIRMED')
```

The test sends 50 requests for one slot at once: one gets `201 Created`, 49 get `409 Conflict`.

## API

| Request | Result |
|---|---|
| `GET /api/resources/1/slots?day=2030-01-15` | Free slots |
| `POST /api/resources/1/bookings` | `201` booked, `200` already processed, `409` taken, `422` not offered |
| `DELETE /api/bookings/{id}` | Cancelled, the slot is free again |

```bash
curl -X POST localhost:8080/api/resources/1/bookings \
  -H "Content-Type: application/json" -H "Idempotency-Key: 7f3c" \
  -d '{"customer": "Ada", "start": "2030-01-15T08:00:00Z", "end": "2030-01-15T08:30:00Z"}'
```

## Run it

```bash
docker compose up --build        # http://localhost:8080
sh ./mvnw verify                 # tests, needs Docker for PostgreSQL
```

Without Docker, point the tests to an empty database: `TEST_DATABASE_URL="jdbc:postgresql://localhost/test?user=me&password=secret"`.

## Design decisions

- **Retries are safe.** Clients send an `Idempotency-Key`. If the network fails after the booking, the same request returns the first result instead of a second booking or a confusing conflict with itself.
- **Time zones are taken seriously.** Opening hours are local time, everything stored is an instant. On the night the clocks change, a six-hour shift has five or seven hourly slots, and there is a test for that.
- **Errors are readable.** Problem documents (RFC 9457) with a title and a reason.
- **SQL instead of an ORM.** Four statements, and the constraint is the point. A mapping layer would hide it.
- **Tests run against a real PostgreSQL.** An in-memory database does not have this constraint and would prove nothing.

## Limits

No authentication, no notifications, no user interface. Anyone who can reach the API can cancel a booking if they know its id, so put it behind a gateway.

## Author

Dr. Sven-Erik Willrich, [svenwillrich.de](https://svenwillrich.de/en/). MIT license.
