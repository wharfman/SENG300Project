/*
 * SchedulingPerformanceTest.java
 *
 * Timing test for brief NFR-03: suggestions for 20 invitees, 20 rooms, a 7-day
 * window and 100 existing events finish within 2 seconds.
 */
package com.campusplan.application.scheduling;

import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.Availability;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomFeature;
import com.campusplan.persistence.InMemoryAvailabilityRepository;
import com.campusplan.persistence.InMemoryEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/** Brief NFR-03 (team NFR-07): {@link SchedulingService#suggest} on the largest dataset the brief allows. */
class SchedulingPerformanceTest {

    /** First day of the 7-day window. */
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 2);

    /** Students S001-S020, all invited to the draft. */
    private static final List<String> STUDENTS =
            IntStream.rangeClosed(1, 20).mapToObj(i -> String.format("S%03d", i)).toList();

    /**
     * A service over 20 rooms, 20 students free every day, 100 scheduled events and draft E001.
     * Each existing event books its own room and day and has two ACCEPTED invitees, so every
     * room and invitee rule has real work to do.
     *
     * @return the service under test
     */
    private static SchedulingService largestDataset() {
        List<Room> rooms = IntStream.rangeClosed(1, 20)
                .mapToObj(i -> new Room(String.format("R%02d", i), "Room " + i, 19 + i, Set.of(RoomFeature.WHITEBOARD)))
                .toList();

        InMemoryAvailabilityRepository availability = new InMemoryAvailabilityRepository();
        for (String student : STUDENTS) {
            Availability free = Availability.empty(student);
            for (int day = 0; day < 7; day++) {
                free = free.with(new AvailabilityInterval(MONDAY.plusDays(day), LocalTime.of(9, 0), LocalTime.of(12, 0)))
                        .with(new AvailabilityInterval(MONDAY.plusDays(day), LocalTime.of(13, 0), LocalTime.of(20, 0)));
            }
            availability.save(free);
        }

        InMemoryEventRepository events = new InMemoryEventRepository();
        for (int k = 0; k < 100; k++) {
            // Room k % 20 on day k / 20, so no room is booked twice at once.
            AvailabilityInterval slot = new AvailabilityInterval(MONDAY.plusDays(k / 20),
                    LocalTime.of(9 + k % 10, 0), LocalTime.of(10 + k % 10, 0));
            Map<String, AttendanceResponse> responses = new LinkedHashMap<>();
            responses.put(STUDENTS.get(k % 20), AttendanceResponse.ACCEPTED);
            responses.put(STUDENTS.get((k + 7) % 20), AttendanceResponse.ACCEPTED);
            EventDetails details = new EventDetails("Existing " + k, new ArrayList<>(responses.keySet()),
                    slot.date(), slot.date(), 60, Set.of(), 2);
            events.save(new Event(String.format("E%03d", k + 2), details, EventStatus.SCHEDULED, responses,
                    rooms.get(k % 20).id(), slot));
        }
        events.save(Event.draft("E001", new EventDetails("Planning meeting", STUDENTS,
                MONDAY, MONDAY.plusDays(6), 120, Set.of(RoomFeature.WHITEBOARD), 15)));

        return new SchedulingService(events, () -> rooms, availability);
    }

    @RepeatedTest(10)
    @DisplayName("NFR-03: Given 20 invitees, 20 rooms, a 7-day window and 100 existing events, when suggestions are generated, then they finish within 2 seconds")
    void nfr03SuggestionsFinishWithinTwoSeconds() {
        SchedulingService service = largestDataset();

        SuggestionResult result = assertTimeout(Duration.ofSeconds(2), () -> service.suggest("E001"));

        // The search does real work: it finds a full top five.
        assertEquals(SchedulingService.MAX_SUGGESTIONS, result.top().size());
    }
}
