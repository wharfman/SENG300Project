
/*
 * ReplacementSuggestionTest.java
 *
 * Unit tests for CR-02 replacement suggestions, including
 * reservation conflicts, attendance commitments and planning constraints.
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.Room;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.InMemoryAvailabilityRepository;
import com.campusplan.persistence.InMemoryEventRepository;
import com.campusplan.domain.RoomFeature;
import com.campusplan.application.command.CommandHistory;
import com.campusplan.domain.RoomClosures;
import com.campusplan.persistence.InMemoryClosureRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.campusplan.application.scheduling.SchedulingFixtures.DAY;
import static com.campusplan.application.scheduling.SchedulingFixtures.scheduled;
import static com.campusplan.application.scheduling.SchedulingFixtures.slot;
import static com.campusplan.domain.AttendanceResponse.ACCEPTED;
import static com.campusplan.domain.AttendanceResponse.PENDING;
import static org.junit.jupiter.api.Assertions.*;

/** Tests replacement suggestions for scheduled events (CR-02). */
class ReplacementSuggestionTest {

    private final InMemoryClosureRepository closures =
        new InMemoryClosureRepository();

    private final InMemoryEventRepository events =
            new InMemoryEventRepository();

    private final InMemoryAvailabilityRepository availability =
            new InMemoryAvailabilityRepository();

    private SchedulingService service(Room... catalogue) {
        return new SchedulingService(
            events, () -> List.of(catalogue), availability,
            closures, new CommandHistory());
    }

    private void free(AvailabilityInterval interval, String... students) {
        for (String student : students) {
            Availability current = availability.findByStudentId(student)
                    .orElse(Availability.empty(student));
            availability.save(current.with(interval));
        }
    }

    private Event storeScheduled() {
        Event event = scheduled("E001", "R01",
                slot("13:00", "14:00"),
                Map.of("S001", ACCEPTED, "S002", PENDING));

        events.save(event);
        return event;
    }

    @Test
    @DisplayName("Replacement suggestions exclude the current room and time")
    void excludesCurrentReservation() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002");

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertFalse(result.top().isEmpty());

        assertTrue(result.top().stream().noneMatch(s ->
                s.roomId().equals(original.roomId())
                        && s.slot().equals(original.slot())));
    }

    @Test
    @DisplayName("Replacement suggestions ignore the event's own accepted commitments")
    void ignoresOwnAcceptedCommitments() {
        storeScheduled();
        free(slot("13:00", "14:00"), "S001", "S002");

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertEquals(1, result.top().size());

        Suggestion replacement = result.top().get(0);

        assertEquals("R02", replacement.roomId());
        assertEquals(slot("13:00", "14:00"), replacement.slot());
        assertEquals(2, replacement.eligibleCount());
        assertTrue(replacement.eligible().contains("S001"));
        assertTrue(replacement.ineligibleReasons().isEmpty());
    }

    @Test
    @DisplayName("Replacement suggestions ignore the event's own room reservation")
    void ignoresOwnRoomReservation() {
        storeScheduled();
        free(slot("13:00", "14:30"), "S001", "S002");

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()))
                .suggestReplacements("E001");

        assertEquals(1, result.top().size());
        assertEquals("R01", result.top().get(0).roomId());
        assertEquals(slot("13:30", "14:30"),
                result.top().get(0).slot());
    }

    @Test
    @DisplayName("Other events' room reservations still block replacements")
    void respectsOtherRoomReservations() {
        storeScheduled();

        events.save(scheduled("E101", "R02",
                slot("13:00", "14:00"),
                Map.of("S101", PENDING, "S102", PENDING)));

        free(slot("13:00", "14:00"), "S001", "S002");

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertTrue(result.top().isEmpty());
        assertTrue(result.rejectedForRoom() > 0);
    }

    @Test
    @DisplayName("Other accepted commitments still affect replacement eligibility")
    void respectsOtherAcceptedCommitments() {
        Event original = new Event("E001",
                new EventDetails("Meeting",
                        List.of("S001", "S002", "S003"),
                        DAY, DAY, 60, Set.of(), 2),
                com.campusplan.domain.EventStatus.SCHEDULED,
                Map.of("S001", ACCEPTED,
                        "S002", PENDING,
                        "S003", PENDING),
                "R01", slot("13:00", "14:00"));

        events.save(original);

        events.save(scheduled("E101", "R03",
                slot("14:00", "15:00"),
                Map.of("S001", ACCEPTED, "S101", PENDING)));

        free(slot("14:00", "15:00"), "S001", "S002", "S003");

        SuggestionResult result = service(
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertEquals(1, result.top().size());

        Suggestion replacement = result.top().get(0);

        assertEquals(List.of("S002", "S003"), replacement.eligible());
        assertEquals(Map.of("S001", "already accepted E101"),
                replacement.ineligibleReasons());
    }

    @Test
    @DisplayName("Replacement suggestions retain the original planning constraints")
    void retainsOriginalPlanningConstraints() {
        Event original = new Event("E001",
                new EventDetails("Meeting",
                        List.of("S001", "S002"),
                        DAY, DAY, 60, Set.of(RoomFeature.PROJECTOR), 2),
                com.campusplan.domain.EventStatus.SCHEDULED,
                Map.of("S001", ACCEPTED, "S002", PENDING),
                "R01", slot("13:00", "14:00"));

        events.save(original);

        free(slot("13:00", "14:00"), "S001", "S002");

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of(RoomFeature.PROJECTOR)),
                new Room("R02", "Hub", 6, Set.of()),
                new Room("R03", "Den", 1, Set.of(RoomFeature.PROJECTOR)),
                new Room("R04", "Hall", 6, Set.of(RoomFeature.PROJECTOR)))
                .suggestReplacements("E001");

        assertEquals(1, result.top().size());
        assertEquals("R04", result.top().get(0).roomId());
        assertEquals(slot("13:00", "14:00"),
                result.top().get(0).slot());
        assertEquals(2, result.top().get(0).eligibleCount());
    }

    @Test
    @DisplayName("No qualifying replacement returns an empty result with rejection counts")
    void explainsNoQualifyingReplacement() {
        storeScheduled();

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()))
                .suggestReplacements("E001");

        assertTrue(result.top().isEmpty());
        assertEquals(0, result.rejectedForRoom());
        assertEquals(26, result.rejectedForAttendance());
    }

    @Test
    @DisplayName("Generating replacement suggestions does not modify stored events")
    void suggestionsDoNotModifyEvents() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002");

        service(new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertEquals(List.of(original), events.findAll());
        assertTrue(original.history().isEmpty());
    }

    @Test
    @DisplayName("Draft events cannot receive replacement suggestions")
    void rejectsDraftEvents() {
        events.save(Event.draft("E001",
                new EventDetails("Meeting",
                        List.of("S001", "S002"),
                        DAY, DAY, 60, Set.of(), 2)));

        assertThrows(ValidationException.class,
                () -> service().suggestReplacements("E001"));
    }

    @Test
    @DisplayName("Cancelled events cannot receive replacement suggestions")
    void rejectsCancelledEvents() {
        Event original = storeScheduled();
        events.save(original.cancel());

        assertThrows(ValidationException.class,
                () -> service().suggestReplacements("E001"));
    }

    @Test
    @DisplayName("Unknown events cannot receive replacement suggestions")
    void rejectsUnknownEvents() {
        assertThrows(ValidationException.class,
                () -> service().suggestReplacements("E999"));
    }


    @Test
    @DisplayName("A flagged event can receive replacements in open rooms")
    void flaggedEventCanReceiveReplacements() {
        Event original = storeScheduled();

        free(slot("13:00", "14:00"), "S001", "S002");

        closures.save(RoomClosures.empty("R01")
                .with(slot("13:30", "14:30")));

        SchedulingService scheduling = service(
                new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()));

        assertTrue(scheduling.needsReplan(original.id()));

        SuggestionResult result =
                scheduling.suggestReplacements("E001");

        assertEquals(1, result.top().size());
        assertEquals("R02", result.top().get(0).roomId());
        assertEquals(original.slot(), result.top().get(0).slot());
        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Replacement suggestions reject rooms with overlapping closures")
    void rejectsClosedReplacementRooms() {
        storeScheduled();

        free(slot("13:00", "14:00"), "S001", "S002");

        closures.save(RoomClosures.empty("R02")
                .with(slot("13:30", "14:30")));

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertTrue(result.top().isEmpty());
        assertTrue(result.rejectedForRoom() > 0);
    }

    @Test
    @DisplayName("Replacement suggestions allow rooms with adjacent closures")
    void allowsAdjacentClosures() {
        storeScheduled();

        free(slot("13:00", "14:00"), "S001", "S002");

        closures.save(RoomClosures.empty("R02")
                .with(slot("14:00", "15:00")));

        SuggestionResult result = service(
                new Room("R01", "Lab", 6, Set.of()),
                new Room("R02", "Hub", 6, Set.of()))
                .suggestReplacements("E001");

        assertEquals(1, result.top().size());
        assertEquals("R02", result.top().get(0).roomId());
        assertEquals(slot("13:00", "14:00"),
                result.top().get(0).slot());
    }

}
