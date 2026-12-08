/*
 * ScheduleUndoTest.java
 *
 * Unit tests for undoing and redoing scheduling, cancelling and attendance responses (FR-08):
 * the event and its room reservation are restored together.
 */
package com.campusplan.application.scheduling;

import com.campusplan.application.command.CommandHistory;
import com.campusplan.domain.Availability;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.InMemoryAvailabilityRepository;
import com.campusplan.persistence.InMemoryClosureRepository;
import com.campusplan.persistence.InMemoryEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.campusplan.application.scheduling.SchedulingFixtures.DAY;
import static com.campusplan.application.scheduling.SchedulingFixtures.scheduled;
import static com.campusplan.application.scheduling.SchedulingFixtures.slot;
import static com.campusplan.domain.AttendanceResponse.ACCEPTED;
import static com.campusplan.domain.AttendanceResponse.DECLINED;
import static com.campusplan.domain.AttendanceResponse.PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Undo and redo of {@link SchedulingService#confirm}, {@link SchedulingService#cancel} and
 * {@link SchedulingService#recordResponse}.
 */
class ScheduleUndoTest {

    /** Event storage shared by the service and the test. */
    private final InMemoryEventRepository events = new InMemoryEventRepository();

    /** Availability storage shared by the service and the test. */
    private final InMemoryAvailabilityRepository availability = new InMemoryAvailabilityRepository();

    /** The history every change is recorded in. */
    private final CommandHistory history = new CommandHistory();

    /** Service under test, over one room that seats six. */
    private final SchedulingService service = new SchedulingService(events,
            () -> List.of(new Room("R01", "Lab", 6, Set.of())), availability, new InMemoryClosureRepository(), history);

    /**
     * Stores drafts E001 (S001, S002) and E002 (S003, S004), each 60 minutes on the same day
     * with minimum 2. Every invitee is free 13:00-14:00 only, so both events need R01 at 13:00
     * and only one of them can have it.
     */
    @BeforeEach
    void setUp() {
        events.save(Event.draft("E001", new EventDetails("Project meeting", List.of("S001", "S002"), DAY, DAY, 60, Set.of(), 2)));
        events.save(Event.draft("E002", new EventDetails("Study group", List.of("S003", "S004"), DAY, DAY, 60, Set.of(), 2)));
        for (String student : List.of("S001", "S002", "S003", "S004")) {
            availability.save(new Availability(student, List.of(slot("13:00", "14:00"))));
        }
    }

    /**
     * Schedules an event in its best suggestion.
     *
     * @param eventId the draft to schedule
     * @return the scheduled event
     */
    private Event scheduleBest(String eventId) {
        return service.confirm(eventId, service.suggest(eventId).top().get(0));
    }

    @Test
    @DisplayName("Given a confirmed suggestion, when it is undone, then the event is DRAFT again with no room or time and the room is free for another event")
    void undoConfirmationRestoresDraftAndFreesRoom() {
        Event draft = events.findById("E001").orElseThrow();
        scheduleBest("E001");
        assertEquals(List.of(), service.suggest("E002").top());

        assertEquals("Schedule event E001 Project meeting in R01 on 2026-11-03 13:00-14:00", history.undo());

        Event restored = events.findById("E001").orElseThrow();
        assertEquals(draft, restored);
        assertEquals(EventStatus.DRAFT, restored.status());
        assertNull(restored.roomId());
        assertNull(restored.slot());
        List<Suggestion> forE002 = service.suggest("E002").top();
        assertEquals(1, forE002.size());
        assertEquals("R01", forE002.get(0).roomId());
    }

    @Test
    @DisplayName("Given an undone confirmation, when it is redone, then the event is SCHEDULED again in the same room and time")
    void redoConfirmation() {
        Event scheduled = scheduleBest("E001");
        history.undo();

        history.redo();

        assertEquals(scheduled, events.findById("E001").orElseThrow());
        assertEquals("R01", scheduled.roomId());
        assertEquals(slot("13:00", "14:00"), scheduled.slot());
    }

    @Test
    @DisplayName("Given an undone confirmation, when another event takes the freed room, then the first confirmation can no longer be redone")
    void newBookingAfterUndoClearsRedo() {
        scheduleBest("E001");
        history.undo();

        scheduleBest("E002");

        assertEquals("Nothing to redo.", assertThrows(ValidationException.class, history::redo).getMessage());
        assertEquals(EventStatus.DRAFT, events.findById("E001").orElseThrow().status());
        assertEquals("R01", events.findById("E002").orElseThrow().roomId());
    }

    @Test
    @DisplayName("Given a cancelled event, when the cancellation is undone, then it is SCHEDULED again with its room, time and responses")
    void undoCancellationRestoresBooking() {
        Event booked = scheduled("E101", "R01", slot("15:00", "16:00"), Map.of("S005", ACCEPTED, "S006", DECLINED));
        events.save(booked);
        service.cancel("E101");

        assertEquals("Cancel event E101 Booked", history.undo());

        assertEquals(booked, events.findById("E101").orElseThrow());
        assertEquals("Cancel event E101 Booked", history.redo());
        assertEquals(EventStatus.CANCELLED, events.findById("E101").orElseThrow().status());
    }

    @Test
    @DisplayName("Given a suggestion that is no longer valid, when it is confirmed, then it is rejected and nothing enters the history")
    void rejectedConfirmationIsNotRecorded() {
        Suggestion stale = service.suggest("E002").top().get(0);
        scheduleBest("E001");

        assertThrows(ValidationException.class, () -> service.confirm("E002", stale));
        assertThrows(ValidationException.class, () -> service.cancel("E002"));

        assertEquals("Schedule event E001 Project meeting in R01 on 2026-11-03 13:00-14:00", history.undo());
        assertFalse(history.canUndo());
    }

    @Test
    @DisplayName("Given a recorded acceptance, when it is undone and redone, then the response goes back to PENDING and then to ACCEPTED")
    void undoAndRedoResponse() {
        scheduleBest("E001");
        service.recordResponse("E001", "S001", ACCEPTED);

        assertEquals("Record ACCEPTED for student S001 on event E001 Project meeting", history.undo());
        assertEquals(PENDING, events.findById("E001").orElseThrow().responses().get("S001"));

        assertEquals("Record ACCEPTED for student S001 on event E001 Project meeting", history.redo());
        Event redone = events.findById("E001").orElseThrow();
        assertEquals(ACCEPTED, redone.responses().get("S001"));
        assertEquals(PENDING, redone.responses().get("S002"));
        assertEquals(EventStatus.SCHEDULED, redone.status());
    }

    @Test
    @DisplayName("Given a changed response, when it is undone, then the earlier response is restored rather than PENDING")
    void undoChangedResponseRestoresEarlierResponse() {
        scheduleBest("E001");
        service.recordResponse("E001", "S001", ACCEPTED);
        service.recordResponse("E001", "S001", DECLINED);

        assertEquals("Record DECLINED for student S001 on event E001 Project meeting", history.undo());

        assertEquals(ACCEPTED, events.findById("E001").orElseThrow().responses().get("S001"));
    }

    @Test
    @DisplayName("Given a response the invitee already has, or a rejected acceptance, when it is recorded, then nothing enters the history")
    void unchangedOrRejectedResponseIsNotRecorded() {
        scheduleBest("E001");
        availability.save(new Availability("S002", List.of(slot("15:00", "16:00"))));

        service.recordResponse("E001", "S001", PENDING);
        assertThrows(ValidationException.class, () -> service.recordResponse("E001", "S002", ACCEPTED));
        assertThrows(ValidationException.class, () -> service.recordResponse("E001", "S003", ACCEPTED));

        assertEquals("Schedule event E001 Project meeting in R01 on 2026-11-03 13:00-14:00", history.undo());
        assertFalse(history.canUndo());
    }

    @Test
    @DisplayName("Given an accepted response on a scheduled event, when both are undone, then the response is undone first and the event is a DRAFT with PENDING responses")
    void undoResponseThenScheduling() {
        Event draft = events.findById("E001").orElseThrow();
        scheduleBest("E001");
        service.recordResponse("E001", "S002", ACCEPTED);

        history.undo();
        assertEquals("Schedule event E001 Project meeting in R01 on 2026-11-03 13:00-14:00", history.undo());

        assertEquals(draft, events.findById("E001").orElseThrow());
    }
}
