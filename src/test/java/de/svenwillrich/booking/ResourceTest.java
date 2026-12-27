package de.svenwillrich.booking;

import static org.assertj.core.api.Assertions.assertThat;

import de.svenwillrich.booking.Resource.Slot;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class ResourceTest {

    private static Resource resource(String opens, String closes, int minutes) {
        return new Resource(1, "Room", ZoneId.of("Europe/Berlin"), LocalTime.parse(opens), LocalTime.parse(closes),
                minutes);
    }

    @Test
    void openingHoursFollowLocalTimeInSummerAndWinter() {
        var room = resource("09:00", "17:00", 30);
        assertThat(room.slots(LocalDate.parse("2030-01-15")).getFirst().start()).isEqualTo("2030-01-15T08:00:00Z");
        assertThat(room.slots(LocalDate.parse("2030-07-15")).getFirst().start()).isEqualTo("2030-07-15T07:00:00Z");
    }

    @Test
    void dayWithClockChangeHasOneHourLessOrMore() {
        var nightShift = resource("00:00", "06:00", 60);
        assertThat(nightShift.slots(LocalDate.parse("2030-03-30"))).hasSize(6);
        assertThat(nightShift.slots(LocalDate.parse("2030-03-31"))).hasSize(5);
        assertThat(nightShift.slots(LocalDate.parse("2030-10-27"))).hasSize(7);
    }

    @Test
    void slotThatDoesNotFitBeforeClosingIsLeftOut() {
        assertThat(resource("09:00", "10:45", 30).slots(LocalDate.parse("2030-01-15"))).hasSize(3);
    }

    @Test
    void onlyAlignedSlotsAreOffered() {
        var room = resource("09:00", "17:00", 30);
        Instant nine = Instant.parse("2030-01-15T08:00:00Z");
        assertThat(room.offers(new Slot(nine, nine.plus(Duration.ofMinutes(30))))).isTrue();
        assertThat(room.offers(new Slot(nine, nine.plus(Duration.ofMinutes(60))))).isFalse();
        assertThat(room.offers(new Slot(nine.plusSeconds(60), nine.plusSeconds(1860)))).isFalse();
    }
}
