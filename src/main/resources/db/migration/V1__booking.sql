CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE resource (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name         TEXT NOT NULL,
    zone         TEXT NOT NULL,
    opens        TIME NOT NULL,
    closes       TIME NOT NULL,
    slot_minutes INT  NOT NULL CHECK (slot_minutes BETWEEN 5 AND 480),
    CHECK (opens < closes)
);

CREATE TABLE booking (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    resource_id     BIGINT      NOT NULL REFERENCES resource,
    during          TSTZRANGE   NOT NULL,
    customer        TEXT        NOT NULL,
    status          TEXT        NOT NULL DEFAULT 'CONFIRMED' CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    idempotency_key TEXT        NOT NULL UNIQUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- The heart of the service. Whatever the application does, however many instances run:
    -- two confirmed bookings of one resource can never overlap.
    CONSTRAINT no_double_booking EXCLUDE USING gist (resource_id WITH =, during WITH &&)
        WHERE (status = 'CONFIRMED')
);

INSERT INTO resource (name, zone, opens, closes, slot_minutes)
VALUES ('Consultation', 'Europe/Berlin', '09:00', '17:00', 30),
       ('Workshop room', 'Europe/Berlin', '08:00', '18:00', 60);
