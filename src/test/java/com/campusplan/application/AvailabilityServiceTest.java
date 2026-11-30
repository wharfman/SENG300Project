/*
 * AvailabilityServiceTest.java
 *
 * Unit tests for AvailabilityService: adding, removing, and viewing a student's
 * availability, with unknown students and invalid intervals as error paths.
 */
package com.campusplan.application;

import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Student;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.InMemoryAvailabilityRepository;
import com.campusplan.persistence.InMemoryStudentRepository;
import com.campusplan.persistence.InMemoryEventRepository;
import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link AvailabilityService} operations over in-memory storage, including rejected operations. */
class AvailabilityServiceTest {

    /** A fixed date so tests only vary the times. */
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    /** Service under test, recreated empty for each test. */
    private AvailabilityService service;

    /** Event storage used to check accepted attendance commitments. */
    private InMemoryEventRepository events;

    /** A student who exists in every test. */
    private Student ada;

    /** Starts each test with one student and no availability. */
    @BeforeEach
    void setUp() {
        StudentService students = new StudentService(new InMemoryStudentRepository());
        ada = students.create("Ada", "ada@example.com");
        events = new InMemoryEventRepository();

        service = new AvailabilityService(
                new InMemoryAvailabilityRepository(), students, events);
    }

    /** Builds an interval on {@link #DAY} from "HH:mm" strings. */
    private static AvailabilityInterval on(String start, String end) {
        return new AvailabilityInterval(DAY, LocalTime.parse(start), LocalTime.parse(end));
    }

    /** Stores a scheduled event with the specified response from Ada. */
    private Event storeScheduledEvent(String eventId, String start, String end, AttendanceResponse response) {
        EventDetails details = new EventDetails(
                "Meeting",
                List.of(ada.id(), "S002"),
                DAY, DAY, 60, Set.of(), 2);

        Event event = Event.draft(eventId, details)
                .schedule("R01", on(start, end))
                .withResponse(ada.id(), response);

        events.save(event);
        return event;
    }

    @Test
    @DisplayName("Given a student with no availability, when it is viewed, then the list is empty")
    void newStudentHasNoAvailability() {
        assertEquals(List.of(), service.get(ada.id()));
    }

    @Test
    @DisplayName("Given a student, when overlapping and adjacent intervals are added, then the stored availability is merged")
    void addMergesAndStores() {
        service.add(ada.id(), DAY, LocalTime.of(9, 0), LocalTime.of(10, 0));
        service.add(ada.id(), DAY, LocalTime.of(10, 0), LocalTime.of(11, 0));
        List<AvailabilityInterval> result = service.add(ada.id(), DAY, LocalTime.of(10, 30), LocalTime.of(12, 0));

        assertEquals(List.of(on("09:00", "12:00")), result);
        assertEquals(result, service.get(ada.id()));
    }

    @Test
    @DisplayName("Given a student with availability, when part of it is removed, then the stored availability is updated")
    void removeUpdatesStoredAvailability() {
        service.add(ada.id(), DAY, LocalTime.of(9, 0), LocalTime.of(12, 0));

        service.remove(ada.id(), DAY, LocalTime.of(9, 0), LocalTime.of(10, 0));

        assertEquals(List.of(on("10:00", "12:00")), service.get(ada.id()));
    }

    @Test
    @DisplayName("Given a padded student ID, when availability is added, then the student is found")
    void trimsStudentId() {
        service.add("  " + ada.id() + " ", DAY, LocalTime.of(9, 0), LocalTime.of(10, 0));

        assertEquals(List.of(on("09:00", "10:00")), service.get(ada.id()));
    }

    @Test
    @DisplayName("Given no student with an ID, when availability is added, removed, or viewed, then it is rejected")
    void rejectsUnknownStudent() {
        assertThrows(ValidationException.class,
                () -> service.add("S999", DAY, LocalTime.of(9, 0), LocalTime.of(10, 0)));
        assertThrows(ValidationException.class,
                () -> service.remove("S999", DAY, LocalTime.of(9, 0), LocalTime.of(10, 0)));
        assertThrows(ValidationException.class, () -> service.get("S999"));
    }

    @Test
    @DisplayName("Given existing availability, when an invalid interval is added, then it is rejected and availability is unchanged")
    void rejectsInvalidIntervalWithoutChange() {
        service.add(ada.id(), DAY, LocalTime.of(9, 0), LocalTime.of(10, 0));

        assertThrows(ValidationException.class,
                () -> service.add(ada.id(), DAY, LocalTime.of(21, 30), LocalTime.of(22, 30)));
        assertThrows(ValidationException.class,
                () -> service.add(ada.id(), DAY, LocalTime.of(11, 15), LocalTime.of(12, 0)));
        assertThrows(ValidationException.class,
                () -> service.add(ada.id(), DAY, LocalTime.of(12, 0), LocalTime.of(12, 0)));

        assertEquals(List.of(on("09:00", "10:00")), service.get(ada.id()));
    }

    @Test
    @DisplayName("Given existing availability, when time that is not available is removed, then it is rejected and availability is unchanged")
    void rejectsRemovingUnavailableTimeWithoutChange() {
        service.add(ada.id(), DAY, LocalTime.of(9, 0), LocalTime.of(10, 0));

        assertThrows(ValidationException.class,
                () -> service.remove(ada.id(), DAY, LocalTime.of(14, 0), LocalTime.of(15, 0)));

        assertEquals(List.of(on("09:00", "10:00")), service.get(ada.id()));
    }

    @Test
    @DisplayName("Given availability 10:00-14:00, when checking an event, then only a fully covered event counts as available")
    void isAvailableRequiresFullCoverage() {
        service.add(ada.id(), DAY, LocalTime.of(10, 0), LocalTime.of(14, 0));

        assertTrue(service.isAvailable(ada.id(), DAY, LocalTime.of(10, 0), LocalTime.of(14, 0)));
        assertFalse(service.isAvailable(ada.id(), DAY, LocalTime.of(13, 30), LocalTime.of(14, 30)));
    }

    @Test
    @DisplayName("Given an accepted event, when part of its availability is removed, then the removal is rejected")
    void rejectsPartialRemovalOfAcceptedAvailability() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        Event event = storeScheduledEvent(
                "E001", "10:00", "11:00",
                AttendanceResponse.ACCEPTED);

        ValidationException error = assertThrows(
                ValidationException.class, () ->
                        service.remove(ada.id(), DAY,
                                LocalTime.of(10, 30), LocalTime.of(11, 0)));

        assertTrue(error.getMessage().contains("E001"));
        assertEquals(List.of(on("09:00", "12:00")),
                service.get(ada.id()));
        assertEquals(List.of(event), events.findAll());
    }

    @Test
    @DisplayName("Given an accepted event, when its entire availability is removed, then the removal is rejected")
    void rejectsCompleteRemovalOfAcceptedAvailability() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        Event event = storeScheduledEvent(
                "E001", "10:00", "11:00",
                AttendanceResponse.ACCEPTED);

        ValidationException error = assertThrows(
                ValidationException.class, () ->
                        service.remove(ada.id(), DAY,
                                LocalTime.of(9, 0), LocalTime.of(12, 0)));

        assertTrue(error.getMessage().contains("E001"));
        assertEquals(List.of(on("09:00", "12:00")),
                service.get(ada.id()));
        assertEquals(List.of(event), events.findAll());
    }

    @Test
    @DisplayName("Given an accepted event, when availability ending at its start is removed, then the removal succeeds")
    void allowsRemovalAdjacentToAcceptedEvent() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        Event event = storeScheduledEvent(
                "E001", "10:00", "11:00",
                AttendanceResponse.ACCEPTED);

        List<AvailabilityInterval> result = service.remove(
                ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(10, 0));

        assertEquals(List.of(on("10:00", "12:00")), result);
        assertEquals(result, service.get(ada.id()));
        assertEquals(List.of(event), events.findAll());
    }

    @Test
    @DisplayName("Given a pending response, when event availability is removed, then the removal succeeds")
    void allowsRemovalForPendingResponse() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        Event event = storeScheduledEvent(
                "E001", "10:00", "11:00",
                AttendanceResponse.PENDING);

        List<AvailabilityInterval> result = service.remove(
                ada.id(), DAY,
                LocalTime.of(10, 0), LocalTime.of(11, 0));

        assertEquals(List.of(
                on("09:00", "10:00"),
                on("11:00", "12:00")), result);

        assertEquals(result, service.get(ada.id()));
        assertEquals(List.of(event), events.findAll());
    }

    @Test
    @DisplayName("Given a declined response, when event availability is removed, then the removal succeeds")
    void allowsRemovalForDeclinedResponse() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        Event event = storeScheduledEvent(
                "E001", "10:00", "11:00",
                AttendanceResponse.DECLINED);

        List<AvailabilityInterval> result = service.remove(
                ada.id(), DAY,
                LocalTime.of(10, 0), LocalTime.of(11, 0));

        assertEquals(List.of(
                on("09:00", "10:00"),
                on("11:00", "12:00")), result);

        assertEquals(result, service.get(ada.id()));
        assertEquals(List.of(event), events.findAll());
    }

    @Test
    @DisplayName("Given a cancelled event with an accepted response, when availability is removed, then the removal succeeds")
    void allowsRemovalForCancelledEvent() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        Event cancelled = storeScheduledEvent(
                "E001", "10:00", "11:00",
                AttendanceResponse.ACCEPTED).cancel();

        events.save(cancelled);

        List<AvailabilityInterval> result = service.remove(
                ada.id(), DAY,
                LocalTime.of(10, 0), LocalTime.of(11, 0));

        assertEquals(List.of(
                on("09:00", "10:00"),
                on("11:00", "12:00")), result);

        assertEquals(result, service.get(ada.id()));
        assertEquals(List.of(cancelled), events.findAll());
    }

    @Test
    @DisplayName("Given multiple accepted events, when their availability is removed, then all affected events are identified")
    void identifiesMultipleAcceptedEventConflicts() {
        service.add(ada.id(), DAY,
                LocalTime.of(9, 0), LocalTime.of(12, 0));

        storeScheduledEvent(
                "E001", "09:00", "10:00",
                AttendanceResponse.ACCEPTED);

        storeScheduledEvent(
                "E002", "10:00", "11:00",
                AttendanceResponse.ACCEPTED);

        List<Event> before = events.findAll();

        ValidationException error = assertThrows(
                ValidationException.class, () ->
                        service.remove(ada.id(), DAY,
                                LocalTime.of(9, 30), LocalTime.of(10, 30)));

        assertTrue(error.getMessage().contains("E001"));
        assertTrue(error.getMessage().contains("E002"));

        assertEquals(List.of(on("09:00", "12:00")),
                service.get(ada.id()));
        assertEquals(before, events.findAll());
    }
}
