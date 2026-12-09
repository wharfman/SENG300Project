
/*
 * ReplacementPreviewTest.java
 *
 * Unit tests for replacement previews, eligibility changes,
 * attendance response resets and validation (CR-02).
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.InMemoryAvailabilityRepository;
import com.campusplan.persistence.InMemoryEventRepository;
import com.campusplan.application.command.CommandHistory;
import com.campusplan.domain.RoomClosures;
import com.campusplan.persistence.InMemoryClosureRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.campusplan.application.scheduling.SchedulingFixtures.DAY;
import static com.campusplan.application.scheduling.SchedulingFixtures.slot;
import static com.campusplan.domain.AttendanceResponse.ACCEPTED;
import static com.campusplan.domain.AttendanceResponse.DECLINED;
import static com.campusplan.domain.AttendanceResponse.PENDING;
import static org.junit.jupiter.api.Assertions.*;

/** Tests read-only replacement previews for scheduled events. */
class ReplacementPreviewTest {

    private final InMemoryEventRepository events =
            new InMemoryEventRepository();

    private final InMemoryAvailabilityRepository availability =
            new InMemoryAvailabilityRepository();

    private SchedulingService service() {
    return new SchedulingService(events,
            () -> List.of(
                    new Room("R01", "Lab", 6, Set.of()),
                    new Room("R02", "Hub", 6, Set.of())),
            availability, closures, history);
    }

    private final InMemoryClosureRepository closures =
        new InMemoryClosureRepository();

    private final CommandHistory history =
            new CommandHistory();

    private void free(AvailabilityInterval interval, String... students) {
        for (String student : students) {
            Availability current = availability.findByStudentId(student)
                    .orElse(Availability.empty(student));

            availability.save(current.with(interval));
        }
    }

    private Event storeScheduled() {
        Event event = new Event("E001",
                new EventDetails("Meeting",
                        List.of("S001", "S002", "S003"),
                        DAY, DAY, 60, Set.of(), 2),
                EventStatus.SCHEDULED,
                Map.of("S001", ACCEPTED,
                        "S002", DECLINED,
                        "S003", PENDING),
                "R01", slot("13:00", "14:00"));

        events.save(event);
        return event;
    }

    private Suggestion proposed(String roomId, AvailabilityInterval time) {
        return new Suggestion(roomId, time, List.of(), Map.of());
    }

    @Test
    @DisplayName("Preview identifies the original and proposed reservations")
    void identifiesOriginalAndProposedPlans() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        ReplacementPreview preview = service().previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        assertEquals(original, preview.original());
        assertEquals("R02", preview.proposed().roomId());
        assertEquals(slot("14:00", "15:00"),
                preview.proposed().slot());
        assertTrue(preview.timeChanged());
    }

    @Test
    @DisplayName("Room-only replacement previews preserve attendance responses")
    void roomOnlyPreviewPreservesResponses() {
        storeScheduled();
        free(slot("13:00", "14:00"), "S001", "S002", "S003");

        ReplacementPreview preview = service().previewReplacement(
                "E001", proposed("R02", slot("13:00", "14:00")));

        assertFalse(preview.timeChanged());
        assertTrue(preview.responsesToReset().isEmpty());
        assertTrue(preview.losingEligibility().isEmpty());
    }

    @Test
    @DisplayName("Time change previews identify responses that would reset")
    void timeChangeIdentifiesResponseResets() {
        storeScheduled();
        free(slot("14:00", "15:00"), "S001", "S002", "S003");

        ReplacementPreview preview = service().previewReplacement(
                "E001", proposed("R01", slot("14:00", "15:00")));

        assertTrue(preview.timeChanged());

        assertEquals(Map.of(
                "S001", ACCEPTED,
                "S002", DECLINED),
                preview.responsesToReset());
    }

    @Test
    @DisplayName("Preview identifies students who would lose eligibility")
    void identifiesStudentsLosingEligibility() {
        storeScheduled();

        free(slot("13:00", "15:00"), "S001", "S002");
        free(slot("13:00", "14:00"), "S003");

        ReplacementPreview preview = service().previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        assertEquals(List.of("S001", "S002"),
                preview.proposed().eligible());

        assertEquals(List.of("S003"),
                preview.losingEligibility());

        assertTrue(preview.proposed().ineligibleReasons()
                .containsKey("S003"));
    }

    @Test
    @DisplayName("Preview recalculates eligibility instead of trusting a suggestion")
    void recalculatesProposedEligibility() {
        storeScheduled();
        free(slot("13:00", "14:00"), "S001", "S002");

        Suggestion inaccurate = new Suggestion(
                "R02", slot("13:00", "14:00"),
                List.of("S001", "S002", "S003"), Map.of());

        ReplacementPreview preview =
                service().previewReplacement("E001", inaccurate);

        assertEquals(List.of("S001", "S002"),
                preview.proposed().eligible());

        assertTrue(preview.proposed().ineligibleReasons()
                .containsKey("S003"));
    }

    @Test
    @DisplayName("Generating and discarding a preview changes nothing")
    void discardedPreviewChangesNothing() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        service().previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        assertEquals(List.of(original), events.findAll());
        assertTrue(original.history().isEmpty());
        assertEquals(ACCEPTED, original.responses().get("S001"));
        assertEquals(DECLINED, original.responses().get("S002"));
    }

    @Test
    @DisplayName("Preview rejects the current reservation as a replacement")
    void rejectsIdenticalReplacement() {
        Event original = storeScheduled();

        assertThrows(ValidationException.class,
                () -> service().previewReplacement(
                        "E001", proposed("R01", original.slot())));

        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Preview rejects replacements below minimum attendance")
    void rejectsInsufficientAttendance() {
        Event original = storeScheduled();
        free(slot("14:00", "15:00"), "S001");

        ValidationException error = assertThrows(
                ValidationException.class,
                () -> service().previewReplacement(
                        "E001", proposed("R02", slot("14:00", "15:00"))));

        assertTrue(error.getMessage().contains("minimum"));
        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Preview rejects an unknown replacement room")
    void rejectsUnknownRoom() {
        Event original = storeScheduled();

        assertThrows(ValidationException.class,
                () -> service().previewReplacement(
                        "E001", proposed("R99", slot("14:00", "15:00"))));

        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Preview rejects a replacement with an incorrect duration")
    void rejectsIncorrectDuration() {
        Event original = storeScheduled();

        assertThrows(ValidationException.class,
                () -> service().previewReplacement(
                        "E001", proposed("R02", slot("14:00", "14:30"))));

        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Preview collections cannot be modified")
    void previewIsReadOnly() {
        storeScheduled();

        free(slot("13:00", "15:00"), "S001", "S002");
        free(slot("13:00", "14:00"), "S003");

        ReplacementPreview preview = service().previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        assertThrows(UnsupportedOperationException.class,
                () -> preview.losingEligibility().clear());

        assertThrows(UnsupportedOperationException.class,
                () -> preview.responsesToReset().clear());
    }

    @Test
    @DisplayName("Confirming a room-only replacement preserves responses")
    void confirmsRoomOnlyReplacement() {
        Event original = storeScheduled();
        free(slot("13:00", "14:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", original.slot()));

        Event replacement = scheduling.confirmReplacement(preview);

        assertEquals("R02", replacement.roomId());
        assertEquals(original.slot(), replacement.slot());
        assertEquals(original.responses(), replacement.responses());
        assertEquals(EventStatus.SCHEDULED, replacement.status());
        assertEquals(List.of(replacement), events.findAll());
    }

    @Test
    @DisplayName("Confirming a time change resets every response")
    void confirmsTimeChange() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        Event replacement = scheduling.confirmReplacement(preview);

        assertEquals("R02", replacement.roomId());
        assertEquals(slot("14:00", "15:00"), replacement.slot());

        assertEquals(Map.of(
                "S001", PENDING,
                "S002", PENDING,
                "S003", PENDING), replacement.responses());

        assertEquals(original.details(), replacement.details());
        assertEquals(original.id(), replacement.id());
        assertEquals(List.of(replacement), events.findAll());
    }

    @Test
    @DisplayName("Confirmation records the previous plan and responses")
    void confirmationRecordsHistory() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        Event replacement = scheduling.confirmReplacement(
                scheduling.previewReplacement(
                        "E001", proposed("R02", slot("14:00", "15:00"))));

        assertEquals(1, replacement.history().size());

        var previous = replacement.history().get(0);

        assertEquals(original.roomId(), previous.roomId());
        assertEquals(original.slot(), previous.slot());
        assertEquals(original.responses(), previous.responses());
    }

    @Test
    @DisplayName("Confirmation rejects a preview after the event changes")
    void rejectsChangedOriginalEvent() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        Event changed = original.withResponse("S002", PENDING);
        events.save(changed);

        assertThrows(ValidationException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(List.of(changed), events.findAll());
        assertTrue(changed.history().isEmpty());
    }

    @Test
    @DisplayName("Confirmation rejects a newly unavailable replacement")
    void rejectsUnavailableReplacement() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        availability.save(Availability.empty("S002"));
        availability.save(Availability.empty("S003"));

        assertThrows(ValidationException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(List.of(original), events.findAll());
        assertTrue(original.history().isEmpty());
    }

    @Test
    @DisplayName("Confirmation rejects changed eligibility even above minimum attendance")
    void rejectsChangedPreviewConsequences() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        availability.save(Availability.empty("S003"));

        assertThrows(ValidationException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(List.of(original), events.findAll());
        assertTrue(original.history().isEmpty());
    }

    @Test
    @DisplayName("A confirmed preview cannot be confirmed a second time")
    void rejectsRepeatedConfirmation() {
        Event original = storeScheduled();
        free(slot("13:00", "14:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", original.slot()));

        Event replacement = scheduling.confirmReplacement(preview);

        assertThrows(ValidationException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(List.of(replacement), events.findAll());
        assertEquals(1, replacement.history().size());
    }

    @Test
    @DisplayName("Confirmation rejects a missing preview without changing storage")
    void rejectsMissingPreview() {
        Event original = storeScheduled();

        assertThrows(ValidationException.class,
                () -> service().confirmReplacement(null));

        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Undo restores the complete original event and redo reapplies the replacement")
    void undoAndRedoReplacement() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        Event replacement = scheduling.confirmReplacement(
                scheduling.previewReplacement(
                        "E001", proposed("R02", slot("14:00", "15:00"))));

        assertTrue(history.canUndo());
        assertEquals(List.of(replacement), events.findAll());

        history.undo();

        assertEquals(List.of(original), events.findAll());
        assertFalse(history.canUndo());
        assertTrue(history.canRedo());

        history.redo();

        assertEquals(List.of(replacement), events.findAll());
        assertTrue(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test
    @DisplayName("Undo restores NEEDS_REPLAN when the original room remains closed")
    void undoRestoresFlaggedEvent() {
        Event original = storeScheduled();
        free(slot("13:00", "14:00"), "S001", "S002", "S003");

        closures.save(RoomClosures.empty("R01")
                .with(original.slot()));

        SchedulingService scheduling = service();

        assertTrue(scheduling.needsReplan("E001"));

        Event replacement = scheduling.confirmReplacement(
                scheduling.previewReplacement(
                        "E001", proposed("R02", original.slot())));

        assertFalse(scheduling.needsReplan("E001"));

        history.undo();

        assertEquals(List.of(original), events.findAll());
        assertTrue(scheduling.needsReplan("E001"));

        history.redo();

        assertEquals(List.of(replacement), events.findAll());
        assertFalse(scheduling.needsReplan("E001"));
    }

    @Test
    @DisplayName("Confirmation rejects a room closed after the preview")
    void rejectsNewRoomClosure() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        closures.save(RoomClosures.empty("R02")
                .with(slot("14:30", "15:30")));

        assertThrows(ValidationException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(List.of(original), events.findAll());
        assertFalse(history.canUndo());
    }

    @Test
    @DisplayName("Confirmation rejects a room reserved after the preview")
    void rejectsNewRoomReservation() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        ReplacementPreview preview = scheduling.previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        Event conflicting = new Event("E002",
                original.details(),
                EventStatus.SCHEDULED,
                Map.of("S001", PENDING,
                        "S002", PENDING,
                        "S003", PENDING),
                "R02", slot("14:00", "15:00"));

        events.save(conflicting);

        assertThrows(ValidationException.class,
                () -> scheduling.confirmReplacement(preview));

        assertEquals(2, events.findAll().size());
        assertTrue(events.findAll().contains(original));
        assertTrue(events.findAll().contains(conflicting));
        assertFalse(history.canUndo());
    }

    @Test
    @DisplayName("Generating a preview does not create an undoable operation")
    void previewDoesNotEnterCommandHistory() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        service().previewReplacement(
                "E001", proposed("R02", slot("14:00", "15:00")));

        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
        assertEquals(List.of(original), events.findAll());
    }

    @Test
    @DisplayName("Undoing a second replacement preserves earlier rescheduling history")
    void undoPreservesEarlierHistory() {
        Event original = storeScheduled();
        free(slot("13:00", "15:00"), "S001", "S002", "S003");

        SchedulingService scheduling = service();

        Event first = scheduling.confirmReplacement(
                scheduling.previewReplacement(
                        "E001", proposed("R02", original.slot())));

        Event second = scheduling.confirmReplacement(
                scheduling.previewReplacement(
                        "E001", proposed("R01", slot("14:00", "15:00"))));

        assertEquals(2, second.history().size());

        history.undo();

        assertEquals(List.of(first), events.findAll());
        assertEquals(1, events.findAll().get(0).history().size());

        history.undo();

        assertEquals(List.of(original), events.findAll());
        assertTrue(events.findAll().get(0).history().isEmpty());

        history.redo();
        history.redo();

        assertEquals(List.of(second), events.findAll());
        assertEquals(2, events.findAll().get(0).history().size());
    }
}