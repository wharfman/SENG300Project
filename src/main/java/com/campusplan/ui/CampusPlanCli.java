/*
 * CampusPlanCli.java
 *
 * User-interface layer: the interactive, menu-driven command-line interface through
 * which the organizer runs every CampusPlan workflow.
 */
package com.campusplan.ui;

import com.campusplan.application.AvailabilityService;
import com.campusplan.application.ClosureService;
import com.campusplan.application.EventService;
import com.campusplan.application.RoomService;
import com.campusplan.application.RosterExportService;
import com.campusplan.application.SeedLoader;
import com.campusplan.application.StudentService;
import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.scheduling.SchedulingService;
import com.campusplan.application.scheduling.Suggestion;
import com.campusplan.application.scheduling.SuggestionResult;
import com.campusplan.application.scheduling.ReplacementPreview;
import com.campusplan.domain.ReschedulingHistoryEntry;
import com.campusplan.domain.AttendanceResponse;
import com.campusplan.domain.AvailabilityInterval;
import com.campusplan.domain.Event;
import com.campusplan.domain.EventDetails;
import com.campusplan.domain.EventStatus;
import com.campusplan.domain.Room;
import com.campusplan.domain.RoomClosures;
import com.campusplan.domain.RoomFeature;
import com.campusplan.domain.Student;
import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.StorageException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Menu-driven text interface. Reaching end of input quits.
 *
 * <p>Input and output are injected so the CLI can be driven by tests. Rule violations and
 * storage failures are reported as {@code Error: ...} lines and the menu is shown again;
 * they never end the session. Every change is saved by the storage layer as it happens.
 *
 * <p>The services record every successful change in the {@link CommandHistory} passed in, which
 * must be the same one the services were built with; options 19 and 20 undo and redo those changes.
 */
public class CampusPlanCli {

    /** Main menu, printed before every prompt for an option. */
    private static final String MENU = """

            CampusPlan
              1. Add student
              2. Edit student
              3. View student
              4. Search students
              5. List rooms
              6. Filter rooms
              7. Add availability
              8. Remove availability
              9. View availability
             10. Create draft event
             11. Edit draft event
             12. View event
             13. List events
             14. Suggest times for event
             15. Schedule event from a suggestion
             16. Cancel scheduled event
             17. Record attendance response
             18. Export event roster
             19. Undo last change
             20. Redo last undone change
             21. Add room closure
             22. Remove room closure
             23. List room closures
             24. Reschedule event
             25. View rescheduling history
              0. Quit""";

    /** Student workflows. */
    private final StudentService students;
    /** Room catalogue queries. */
    private final RoomService rooms;
    /** Availability workflows. */
    private final AvailabilityService availability;
    /** Draft event workflows. */
    private final EventService events;
    /** Event roster export workflows. */
    private final RosterExportService rosterExporter;
    /** Scheduling suggestions. */
    private final SchedulingService scheduling;
    /** Room closure workflows. */
    private final ClosureService closures;
    /** Offers sample data when the application starts empty. */
    private final SeedLoader seed;
    /** Every change made through the services, for undo and redo. */
    private final CommandHistory history;
    /** Operator input, read one line per prompt. */
    private final BufferedReader in;
    /** Prompts and results. */
    private final PrintStream out;

    /**
     * Creates a CLI over the given services and streams.
     *
     * @param students     student workflows
     * @param rooms        room catalogue queries
     * @param availability availability workflows
     * @param events       draft event workflows
     * @param scheduling   scheduling suggestions
     * @param closures     room closure workflows
     * @param seed         seed data offered at startup; {@link SeedLoader#NONE} to never offer it
     * @param history      the undo and redo history the services record their changes in
     * @param in           operator input
     * @param out          destination for prompts and results
     */
    public CampusPlanCli(StudentService students, RoomService rooms, AvailabilityService availability,
                         EventService events, SchedulingService scheduling, ClosureService closures,
                         SeedLoader seed, CommandHistory history, BufferedReader in, PrintStream out) {
        this.students = students;
        this.rooms = rooms;
        this.availability = availability;
        this.events = events;
        this.rosterExporter = new RosterExportService(events, students);
        this.scheduling = scheduling;
        this.closures = closures;
        this.seed = seed;
        this.history = history;
        this.in = in;
        this.out = out;
    }

    /** Offers seed data if the application is empty, then handles menu choices until the operator quits. */
    public void run() {
        offerSeed();
        while (true) {
            out.println(MENU);
            String choice = prompt("Choose an option");
            if (choice == null || choice.equals("0")) {
                out.println("Goodbye.");
                return;
            }
            try {
                switch (choice) {
                    case "1" -> addStudent();
                    case "2" -> editStudent();
                    case "3" -> viewStudent();
                    case "4" -> printStudents(students.search(promptOrEmpty("Name or email contains")));
                    case "5" -> printRooms(rooms.list());
                    case "6" -> filterRooms();
                    case "7" -> changeAvailability(true);
                    case "8" -> changeAvailability(false);
                    case "9" -> viewAvailability();
                    case "10" -> createEvent();
                    case "11" -> editEvent();
                    case "12" -> viewEvent();
                    case "13" -> listEvents();
                    case "14" -> showSuggestions(events.get(promptOrEmpty("Event ID")));
                    case "15" -> scheduleEvent();
                    case "16" -> cancelEvent();
                    case "17" -> recordResponse();
                    case "18" -> exportRoster();
                    case "19" -> out.println("Undone: " + history.undo());
                    case "20" -> out.println("Redone: " + history.redo());
                    case "21" -> addClosure();
                    case "22" -> removeClosure();
                    case "23" -> listClosures();
                    case "24" -> rescheduleEvent();
                    case "25" -> viewReschedulingHistory();
                    default -> out.println("Unknown option: " + choice);
                }
            } catch (ValidationException | StorageException e) {
                out.println("Error: " + e.getMessage());
            }
        }
    }

    /** When there is no saved data, offers each sample dataset or an empty start. Anything else starts empty. */
    private void offerSeed() {
        if (!seed.canLoad()) {
            return;
        }
        List<String> datasets = seed.datasets();
        out.println("No saved data found.");
        for (int i = 0; i < datasets.size(); i++) {
            out.println("  " + (i + 1) + ". " + datasets.get(i));
        }
        out.println("  " + (datasets.size() + 1) + ". Start with no data");
        String answer = promptOrEmpty("Choose how to start");
        int index = answer.matches("\\d+") ? Integer.parseInt(answer) - 1 : -1;
        if (index < 0 || index >= datasets.size()) {
            out.println("Starting with no data.");
            return;
        }
        try {
            seed.load(datasets.get(index));
            out.println("Loaded: " + datasets.get(index));
        } catch (ValidationException | StorageException e) {
            out.println("Error: " + e.getMessage());
        }
    }

    /** Prompts for a name and email and creates the student. */
    private void addStudent() {
        String name = promptOrEmpty("Name");
        String email = promptOrEmpty("Email");
        out.println("Created " + format(students.create(name, email)));
    }

    /** Prompts for a student ID, then for new values; a blank answer keeps the current value. */
    private void editStudent() {
        Student existing = students.get(promptOrEmpty("Student ID"));
        out.println("Editing " + format(existing) + " (leave blank to keep current value)");
        String name = promptOrEmpty("Name [" + existing.name() + "]");
        String email = promptOrEmpty("Email [" + existing.email() + "]");
        // A blank name or email is never valid, so blank can safely mean "unchanged".
        Student updated = students.edit(existing.id(),
                name.isBlank() ? existing.name() : name,
                email.isBlank() ? existing.email() : email);
        out.println("Updated " + format(updated));
    }

    /** Prompts for a student ID and prints that student's details and availability. */
    private void viewStudent() {
        Student student = students.get(promptOrEmpty("Student ID"));
        out.println("ID:    " + student.id());
        out.println("Name:  " + student.name());
        out.println("Email: " + student.email());
        out.println("Availability:");
        printAvailability(availability.get(student.id()));
    }

    /** Prompts for a minimum capacity and required features and prints the matching rooms. */
    private void filterRooms() {
        String capacityInput = promptOrEmpty("Minimum capacity (blank for any)");
        int minCapacity = capacityInput.isBlank() ? 1 : parseCapacity(capacityInput);
        String featureInput = promptOrEmpty("Required features, comma-separated "
                + List.of(RoomFeature.values()) + " (blank for none)");
        printRooms(rooms.filter(minCapacity, parseFeatures(featureInput)));
    }

    /**
     * Prompts for a student and a time block, then adds or removes it.
     *
     * @param add true to add the time, false to remove it
     */
    private void changeAvailability(boolean add) {
        Student student = students.get(promptOrEmpty("Student ID"));
        LocalDate date = parseDate(promptOrEmpty("Date (YYYY-MM-DD)"));
        LocalTime start = parseTime(promptOrEmpty("Start time (HH:MM)"));
        LocalTime end = parseTime(promptOrEmpty("End time (HH:MM)"));
        List<AvailabilityInterval> before = availability.get(student.id());
        List<AvailabilityInterval> after = add
                ? availability.add(student.id(), date, start, end)
                : availability.remove(student.id(), date, start, end);
        if (after.equals(before)) {
            out.println("Nothing changed: " + student.id() + " is already available " + date + " " + start + "-" + end + ".");
        } else {
            out.println((add ? "Added" : "Removed") + " availability for " + student.id() + ".");
        }
        out.println("Availability for " + student.id() + " on " + date + ":");
        printAvailability(after.stream().filter(i -> i.date().equals(date)).toList());
    }

    /** Prompts for a student ID and prints their availability. */
    private void viewAvailability() {
        Student student = students.get(promptOrEmpty("Student ID"));
        out.println("Availability for " + format(student) + ":");
        printAvailability(availability.get(student.id()));
    }

    /** Prompts for every planning field and creates a draft event. */
    private void createEvent() {
        String title = promptOrEmpty("Title");
        List<String> invitees = parseIds(promptOrEmpty("Invitee student IDs, comma-separated"));
        LocalDate firstDay = parseDate(promptOrEmpty("First day (YYYY-MM-DD)"));
        String lastInput = promptOrEmpty("Last day (YYYY-MM-DD, blank for same day)");
        LocalDate lastDay = lastInput.isBlank() ? firstDay : parseDate(lastInput);
        int duration = parseNumber(promptOrEmpty("Duration in minutes"), "Duration");
        Set<RoomFeature> features = parseFeatures(promptOrEmpty("Required features, comma-separated "
                + List.of(RoomFeature.values()) + " (blank for none)"));
        int minimum = parseNumber(promptOrEmpty("Minimum attendance"), "Minimum attendance");
        Event event = events.create(new EventDetails(title, invitees, firstDay, lastDay, duration, features, minimum));
        out.println("Created draft " + format(event));
        reportFittingRooms(event.details());
    }

    /**
     * Tells the organizer how many rooms could host the event, or warns that none can.
     *
     * @param d the event's planning fields
     */
    private void reportFittingRooms(EventDetails d) {
        int invitees = d.inviteeIds().size();
        int fitting = rooms.filter(invitees, d.requiredFeatures()).size();
        if (fitting == 0) {
            out.println("Warning: no room seats all " + invitees + " invitees with the required features,"
                    + " so scheduling will not find any suggestions.");
        } else {
            out.println(fitting + (fitting == 1 ? " room seats" : " rooms seat") + " all " + invitees
                    + " invitees and " + (fitting == 1 ? "has" : "have") + " the required features.");
        }
    }

    /** Prompts for an event ID, then for new planning fields; a blank answer keeps the current value. */
    private void editEvent() {
        Event existing = events.get(promptOrEmpty("Event ID"));
        EventDetails d = existing.details();
        out.println("Editing " + format(existing) + " (leave blank to keep current value)");
        String title = promptOrEmpty("Title [" + d.title() + "]");
        String invitees = promptOrEmpty("Invitee student IDs [" + String.join(", ", d.inviteeIds()) + "]");
        String firstDay = promptOrEmpty("First day [" + d.firstDay() + "]");
        String lastDay = promptOrEmpty("Last day [" + d.lastDay() + "]");
        String duration = promptOrEmpty("Duration in minutes [" + d.durationMinutes() + "]");
        String features = promptOrEmpty("Required features [" + formatFeatures(d.requiredFeatures())
                + "] (type NONE to clear)");
        String minimum = promptOrEmpty("Minimum attendance [" + d.minimumAttendance() + "]");
        EventDetails updated = new EventDetails(
                title.isBlank() ? d.title() : title,
                invitees.isBlank() ? d.inviteeIds() : parseIds(invitees),
                firstDay.isBlank() ? d.firstDay() : parseDate(firstDay),
                lastDay.isBlank() ? d.lastDay() : parseDate(lastDay),
                duration.isBlank() ? d.durationMinutes() : parseNumber(duration, "Duration"),
                // Blank keeps the features, so clearing them needs an explicit word.
                features.isBlank() ? d.requiredFeatures()
                        : features.equalsIgnoreCase("NONE") ? Set.of() : parseFeatures(features),
                minimum.isBlank() ? d.minimumAttendance() : parseNumber(minimum, "Minimum attendance"));
        out.println("Updated " + format(events.edit(existing.id(), updated)));
        reportFittingRooms(updated);
    }

    /** Prompts for an event ID and prints its details and each invitee's response. */
    private void viewEvent() {
        Event event = events.get(promptOrEmpty("Event ID"));
        EventDetails d = event.details();
        out.println("ID:                 " + event.id());
        out.println("Title:              " + d.title());
        out.println("Status:             " + event.status());
        if (event.status() == EventStatus.SCHEDULED) {
            out.println("Room and time:      " + formatBooking(event));
            List<AvailabilityInterval> closed = scheduling.closuresAffecting(event.id());
            if (!closed.isEmpty()) {
                out.println("Needs replan:       " + event.roomId() + " is closed "
                        + closed.stream().map(c -> c.start() + "-" + c.end()).collect(Collectors.joining(", "))
                        + " on " + event.slot().date() + ".");
            }
        }
        out.println("Date window:        " + d.firstDay() + " to " + d.lastDay() + " (" + d.windowDays() + " days)");
        out.println("Duration:           " + d.durationMinutes() + " minutes");
        out.println("Required features:  " + formatFeatures(d.requiredFeatures()));
        out.println("Minimum attendance: " + d.minimumAttendance() + " of " + d.inviteeIds().size());
        if (event.status() == EventStatus.SCHEDULED) {
            out.println("Eligible participants: "
                    + scheduling.eligibleCount(event.id())
                    + " of " + d.inviteeIds().size());
        } else {
            out.println("Eligible participants: N/A");
        }

        long accepted = event.responses().values().stream()
                .filter(response -> response == AttendanceResponse.ACCEPTED)
                .count();

        long pending = event.responses().values().stream()
                .filter(response -> response == AttendanceResponse.PENDING)
                .count();

        long declined = event.responses().values().stream()
                .filter(response -> response == AttendanceResponse.DECLINED)
                .count();

        out.println("Accepted: " + accepted);
        out.println("Pending:  " + pending);
        out.println("Declined: " + declined);

        out.println("Invitees:");
        event.responses().forEach((id, response) ->
                out.printf("  %-5s %-30s %s%n", id, students.get(id).name(), response));
    }

    /** Lists events using optional date and status filters. */
    private void listEvents() {
        String dateInput = promptOrEmpty("Date (YYYY-MM-DD, blank for all)");
        LocalDate date = dateInput.isBlank() ? null : parseDate(dateInput);

        String statusInput = promptOrEmpty(
            "Status (DRAFT, SCHEDULED, CANCELLED, blank for all)");

        EventStatus status = null;

        if (!statusInput.isBlank()) {
            try {
                status = EventStatus.valueOf(statusInput.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Invalid event status.");
            }
        }

        List<Event> all = events.list(date, status);

        if (all.isEmpty()) {
            out.println("No events.");
            return;
        }

        all.forEach(e -> out.println(format(e) + "  (" + e.details().inviteeIds().size() + " invitees)"));
    }

    /** Prompts for a room and a time, closes the room, and lists the scheduled events that now need a replan. */
    private void addClosure() {
        Room room = closures.room(promptOrEmpty("Room ID"));
        AvailabilityInterval closure = closures.add(room.id(), parseDate(promptOrEmpty("Date (YYYY-MM-DD)")),
                parseTime(promptOrEmpty("Start time (HH:MM)")), parseTime(promptOrEmpty("End time (HH:MM)")));
        out.println("Closed " + room.id() + " " + room.name() + " on " + describe(closure) + ".");
        List<Event> affected = closures.affectedEvents(room.id(), closure);
        if (affected.isEmpty()) {
            out.println("No scheduled events are affected.");
        }
        affected.forEach(e -> out.println("Needs replan: " + formatAffected(e)));
    }

    /**
     * Prompts for a room and the exact time of one of its closures, removes it, and lists the events
     * that no longer need a replan. Events still covered by another closure stay flagged.
     */
    private void removeClosure() {
        Room room = closures.room(promptOrEmpty("Room ID"));
        AvailabilityInterval closure = closures.remove(room.id(), parseDate(promptOrEmpty("Date (YYYY-MM-DD)")),
                parseTime(promptOrEmpty("Start time (HH:MM)")), parseTime(promptOrEmpty("End time (HH:MM)")));
        out.println("Reopened " + room.id() + " " + room.name() + " on " + describe(closure) + ".");
        closures.affectedEvents(room.id(), closure).stream()
                .filter(e -> !scheduling.needsReplan(e.id()))
                .forEach(e -> out.println("No longer needs replan: " + formatAffected(e)));
    }

    /** Lists every closure by room, date and time, each with the scheduled events it affects. */
    private void listClosures() {
        List<RoomClosures> all = closures.list();
        if (all.isEmpty()) {
            out.println("No room closures.");
            return;
        }
        Map<String, Room> byId = roomsById();
        for (RoomClosures room : all) {
            for (AvailabilityInterval closure : room.intervals()) {
                out.println(room.roomId() + " " + byId.get(room.roomId()).name() + "  " + describe(closure));
                closures.affectedEvents(room.roomId(), closure)
                        .forEach(e -> out.println("  Needs replan: " + formatAffected(e)));
            }
        }
    }

    /**
     * Formats a closure as {@code 2026-11-02 14:00-16:00}.
     *
     * @param closure the closure
     * @return the display text
     */
    private static String describe(AvailabilityInterval closure) {
        return closure.date() + " " + closure.start() + "-" + closure.end();
    }

    /**
     * Formats an event affected by a closure as {@code E001 Capstone project meeting (R01, 2026-11-02 13:00-15:00)}.
     *
     * @param e a SCHEDULED event
     * @return the display text
     */
    private static String formatAffected(Event e) {
        return e.id() + " " + e.details().title() + " (" + e.roomId() + ", " + describe(e.slot()) + ")";
    }

    /** Prompts for an event ID and exports its roster to a CSV file. */
    private void exportRoster() {
        String eventId = promptOrEmpty("Event ID");
        String destination = promptOrEmpty("Destination file");

        if (destination.isBlank()) {
            throw new ValidationException("Destination file is required.");
        }

        try {
            rosterExporter.exportRoster(eventId, Path.of(destination));
            out.println("Event roster exported successfully.");
        } catch (InvalidPathException e) {
            out.println("Error: Invalid destination path.");
        } catch (IOException e) {
            out.println("Error: Could not export roster: " + e.getMessage());
        }
    }

    /**
     * Prints the top suggestions for a draft event with who can and cannot attend, or, when none
     * qualify, how many candidates were rejected and why.
     *
     * @param event the draft event
     * @return the suggestions printed, in the order numbered; empty if none qualify
     * @throws ValidationException if the event is not a draft
     */
    private List<Suggestion> showSuggestions(Event event) {
        return printSuggestions(event, scheduling.suggest(event.id()), false);
    }

    /**
     * Prints ranked scheduling or replacement suggestions,
     * including eligibility explanations and rejection counts.
     *
     * @param event the event being planned
     * @param result the evaluated suggestions
     * @param replacement true for replacement suggestions
     * @return the suggestions in their displayed order
     */
    private List<Suggestion> printSuggestions(
            Event event, SuggestionResult result, boolean replacement) {

        int invitees = event.details().inviteeIds().size();
        if (result.top().isEmpty()) {
            out.println((replacement ? "No replacement suggestions" : "No suggestions") + ": no room and time can host " + event.id() + " " + event.details().title() + ".");
            out.println((replacement ? "  Rejected for the room (too small, missing a feature, closed, or already booked): " : "  Rejected for the room (too small, missing a feature, or already booked): ") + result.rejectedForRoom());
            out.println("  Rejected for attendance (fewer than " + event.details().minimumAttendance()
                    + " eligible invitees): " + result.rejectedForAttendance());
            return result.top();
        }
        Map<String, Room> roomsById = roomsById();
        out.println((replacement ? "Top replacement suggestions for " : "Top suggestions for ") + event.id() + " " + event.details().title() + (replacement ? " (the current reservation remains until confirmation):" : " (nothing is reserved until an event is scheduled):"));
        int rank = 1;
        for (Suggestion s : result.top()) {
            out.printf("%d. %s %s  %s %s-%s  %d of %d eligible%n", rank++, s.roomId(),
                    roomsById.get(s.roomId()).name(), s.slot().date(), s.slot().start(), s.slot().end(),
                    s.eligibleCount(), invitees);
            out.println("   Eligible: " + s.eligible().stream()
                    .map(id -> id + " " + students.get(id).name()).collect(Collectors.joining(", ")));
            if (s.ineligibleReasons().isEmpty()) {
                out.println("   Not eligible: none");
            } else {
                out.println("   Not eligible:");
                s.ineligibleReasons().forEach((id, reason) ->
                        out.println("     " + id + " " + students.get(id).name() + ": " + reason));
            }
        }
        return result.top();
    }

    /**
     * Prompts for a draft event, shows its suggestions, and schedules the one the organizer picks.
     * The choice is checked again when it is confirmed; a blank answer leaves the event as a draft.
     */
    private void scheduleEvent() {
        Event event = events.get(promptOrEmpty("Event ID"));
        List<Suggestion> shown = showSuggestions(event);
        if (shown.isEmpty()) {
            return;
        }
        String answer = promptOrEmpty("Suggestion to schedule (1-" + shown.size() + ", blank to leave it as a draft)");
        if (answer.isBlank()) {
            out.println("Nothing scheduled; " + event.id() + " is still a draft.");
            return;
        }
        int pick = parseNumber(answer, "Suggestion number");
        if (pick < 1 || pick > shown.size()) {
            throw new ValidationException("Suggestion number must be 1-" + shown.size() + ".");
        }
        Event scheduled = scheduling.confirm(event.id(), shown.get(pick - 1));
        out.println("Scheduled " + scheduled.id() + " " + scheduled.details().title() + " in " + formatBooking(scheduled) + ".");
    }

        /**
         * Offers replacement suggestions for a scheduled event,
         * previews the consequences and confirms only after explicit approval.
         */
        private void rescheduleEvent() {
            Event event = events.get(promptOrEmpty("Event ID"));

            SuggestionResult result =
                    scheduling.suggestReplacements(event.id());

            out.println("Current reservation: " + formatBooking(event));

            if (scheduling.needsReplan(event.id())) {
                out.println("Status: SCHEDULED NEEDS_REPLAN");
            }

            List<Suggestion> shown =
                    printSuggestions(event, result, true);

            if (shown.isEmpty()) {
                out.println("The current reservation and responses remain unchanged.");
                out.println("Leave the event as it is or use option 16 to cancel it.");
                return;
            }

            String answer = promptOrEmpty(
                    "Replacement suggestion (1-" + shown.size()
                            + ", blank to leave unchanged)");

            if (answer.isBlank()) {
                out.println("No replacement selected; nothing changed.");
                return;
            }

            int pick = parseNumber(answer, "Suggestion number");

            if (pick < 1 || pick > shown.size()) {
                throw new ValidationException(
                        "Suggestion number must be 1-" + shown.size() + ".");
            }

            ReplacementPreview preview =
                    scheduling.previewReplacement(
                            event.id(), shown.get(pick - 1));

            printReplacementPreview(preview);

            if (!"YES".equals(promptOrEmpty(
                    "Type YES to confirm the replacement"))) {
                out.println("Replacement discarded; nothing changed.");
                return;
            }

            Event replacement = scheduling.confirmReplacement(preview);

            out.println("Rescheduled " + replacement.id() + " "
                    + replacement.details().title()
                    + " in " + formatBooking(replacement) + ".");

            out.println("Previous reservation and responses saved in rescheduling history.");
        }

        /**
         * Displays the consequences of a replacement before confirmation.
         *
         * @param preview the validated replacement preview
         */
        private void printReplacementPreview(ReplacementPreview preview) {
            Event original = preview.original();
            Suggestion proposed = preview.proposed();

            out.println("Replacement preview for " + original.id() + ":");

            out.println("Current reservation: " + formatBooking(original));

            out.println("Proposed reservation: "
                    + proposed.roomId() + " "
                    + roomsById().get(proposed.roomId()).name()
                    + ", " + describe(proposed.slot()));

            out.println("Eligible students: "
                    + proposed.eligibleCount() + " of "
                    + original.details().inviteeIds().size());

            for (String id : proposed.eligible()) {
                out.println("  " + id + " " + students.get(id).name());
            }

            out.println("Students losing eligibility:");

            if (preview.losingEligibility().isEmpty()) {
                out.println("  None");
            } else {
                for (String id : preview.losingEligibility()) {
                    out.println("  " + id + " " + students.get(id).name()
                            + ": " + proposed.ineligibleReasons().get(id));
                }
            }

            if (preview.timeChanged()) {
                out.println("Date or time changed: all responses will reset to PENDING.");
                out.println("Attendance responses that will change:");

                if (preview.responsesToReset().isEmpty()) {
                    out.println("  None; all responses are already PENDING.");
                } else {
                    original.details().inviteeIds().forEach(id -> {
                        if (preview.responsesToReset().containsKey(id)) {
                            out.println("  " + id + " "
                                    + students.get(id).name() + ": "
                                    + preview.responsesToReset().get(id)
                                    + " -> PENDING");
                        }
                    });
                }
            } else {
                out.println("Room-only change: all attendance responses will be preserved.");
            }

            out.println("Nothing changes until the replacement is confirmed.");
        }

    /**
     * Displays previous reservations and attendance responses
     * in chronological order without modifying the event.
     */
    private void viewReschedulingHistory() {
        Event event = events.get(promptOrEmpty("Event ID"));

        out.println("Rescheduling history for " + event.id()
                + " " + event.details().title() + ":");

        if (event.history().isEmpty()) {
            out.println("No rescheduling history.");
            return;
        }

        Map<String, Room> byId = roomsById();

        int number = 1;

        for (ReschedulingHistoryEntry previous : event.history()) {
            out.println("Previous reservation " + number++ + ":");

            out.println("  Room and time: "
                    + previous.roomId() + " "
                    + byId.get(previous.roomId()).name()
                    + ", " + describe(previous.slot()));

            out.println("  Attendance responses:");

            previous.responses().forEach((id, response) ->
                    out.printf("    %-5s %-30s %s%n",
                            id, students.get(id).name(), response));
        }

        out.println("Current status: " + event.status());

        if (event.status() == EventStatus.SCHEDULED) {
            out.println("Current reservation: " + formatBooking(event));

            if (scheduling.needsReplan(event.id())) {
                out.println("Status: SCHEDULED NEEDS_REPLAN");
            }
        }
    }

    /**
     * Prompts for a scheduled event and cancels it after the organizer types YES. Any other
     * answer changes nothing.
     */
    private void cancelEvent() {
        Event event = events.get(promptOrEmpty("Event ID"));
        // Rejects a draft or cancelled event before asking, without changing anything.
        event.cancel();
        out.println("Cancel " + event.id() + " " + event.details().title() + " in " + formatBooking(event) + "?");
        out.println("Responses are kept, the room is released, and a cancelled event cannot be scheduled again.");
        if (!"YES".equals(promptOrEmpty("Type YES to cancel it"))) {
            out.println("Not cancelled; nothing changed.");
            return;
        }
        Event cancelled = scheduling.cancel(event.id());
        out.println("Cancelled " + cancelled.id() + " " + cancelled.details().title() + "; " + event.roomId() + " is free again.");
    }

    /**
     * Prompts for an event, invitee and attendance response,
     * then records the response through the scheduling service.
     */
    private void recordResponse() {
        String eventId = promptOrEmpty("Event ID");
        String studentId = promptOrEmpty("Student ID");
        String input = promptOrEmpty(
                "Response (PENDING, ACCEPTED, DECLINED)");

        AttendanceResponse response;

        try {
            response = AttendanceResponse.valueOf(
                    input.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ValidationException(
                    "Invalid attendance response. Use PENDING, ACCEPTED or DECLINED.");
        }

        Event updated = scheduling.recordResponse(
                eventId, studentId, response);

        out.println("Recorded " + response + " for student "
                + studentId + " on event " + updated.id() + ".");
    }

    /**
     * Every room in the catalogue, keyed by ID.
     *
     * @return rooms by ID
     */
    private Map<String, Room> roomsById() {
        return rooms.list().stream().collect(Collectors.toMap(Room::id, r -> r));
    }

    /**
     * Formats a scheduled event's room and time as {@code R01 Maple Hall 101, 2026-11-03 13:00-14:00}.
     *
     * @param event a SCHEDULED event
     * @return the display text
     */
    private String formatBooking(Event event) {
        AvailabilityInterval slot = event.slot();
        return event.roomId() + " " + roomsById().get(event.roomId()).name() + ", "
                + slot.date() + " " + slot.start() + "-" + slot.end();
    }

    /**
     * Parses a capacity typed by the operator.
     *
     * @param input trimmed, non-blank text
     * @return the number entered
     * @throws ValidationException if the text is not a whole number
     */
    private static int parseCapacity(String input) {
        try {
            return Integer.parseInt(input);
        } catch (NumberFormatException e) {
            throw new ValidationException("Minimum capacity must be a whole number.");
        }
    }

    /**
     * Parses a whole number typed by the operator.
     *
     * @param input trimmed text
     * @param field name of the field, for the error message
     * @return the number entered
     * @throws ValidationException if the text is not a whole number
     */
    private static int parseNumber(String input, String field) {
        try {
            return Integer.parseInt(input);
        } catch (NumberFormatException e) {
            throw new ValidationException(field + " must be a whole number.");
        }
    }

    /**
     * Parses an ISO date typed by the operator.
     *
     * @param input text such as {@code 2026-11-02}
     * @return the date
     * @throws ValidationException if the text is not a valid date
     */
    private static LocalDate parseDate(String input) {
        try {
            return LocalDate.parse(input);
        } catch (DateTimeParseException e) {
            throw new ValidationException("Date must be a real date written YYYY-MM-DD, such as 2026-11-02.");
        }
    }

    /**
     * Parses a 24-hour time typed by the operator.
     *
     * @param input text such as {@code 09:30}
     * @return the time
     * @throws ValidationException if the text is not a valid time
     */
    private static LocalTime parseTime(String input) {
        try {
            return LocalTime.parse(input);
        } catch (DateTimeParseException e) {
            throw new ValidationException("Time must be written HH:MM in 24-hour time, such as 09:30.");
        }
    }

    /**
     * Splits a comma-separated list of IDs, ignoring empty entries. IDs are trimmed later by the domain.
     *
     * @param input text such as {@code "S001, S002"}
     * @return the IDs in the order typed
     */
    private static List<String> parseIds(String input) {
        return Arrays.stream(input.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /**
     * Parses a comma-separated list of feature names, ignoring case and empty entries.
     *
     * @param input text such as {@code "whiteboard, projector"}; blank means no features
     * @return the features named
     * @throws ValidationException if a name is not a {@link RoomFeature}
     */
    private static Set<RoomFeature> parseFeatures(String input) {
        Set<RoomFeature> features = EnumSet.noneOf(RoomFeature.class);
        for (String part : input.split(",")) {
            String name = part.trim();
            if (name.isEmpty()) {
                continue;
            }
            try {
                features.add(RoomFeature.valueOf(name.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Unknown room feature: " + name + ".");
            }
        }
        return features;
    }

    /**
     * Prints rooms as an aligned table, or a message if there are none.
     *
     * @param list rooms to print
     */
    private void printRooms(List<Room> list) {
        if (list.isEmpty()) {
            out.println("No rooms match.");
            return;
        }
        out.printf("%-5s %-30s %8s  %s%n", "ID", "Name", "Capacity", "Features");
        for (Room room : list) {
            out.printf("%-5s %-30s %8d  %s%n", room.id(), room.name(), room.capacity(),
                    formatFeatures(room.features()));
        }
    }

    /**
     * Prints one line per student, or a message if there are none.
     *
     * @param list students to print
     */
    private void printStudents(List<Student> list) {
        if (list.isEmpty()) {
            out.println("No students found.");
            return;
        }
        list.forEach(s -> out.println(format(s)));
    }

    /**
     * Prints one line per date listing that date's intervals, or a message if there are none.
     *
     * @param list merged intervals to print, sorted by date and start
     */
    private void printAvailability(List<AvailabilityInterval> list) {
        if (list.isEmpty()) {
            out.println("  No availability entered.");
            return;
        }
        // TreeMap keeps dates in order; intervals within a date are already sorted.
        list.stream()
                .collect(Collectors.groupingBy(AvailabilityInterval::date, TreeMap::new,
                        Collectors.mapping(i -> i.start() + "-" + i.end(), Collectors.joining(", "))))
                .forEach((date, times) -> out.println("  " + date + "  " + times));
    }

    /**
     * Formats a student as {@code ID  Name <email>}.
     *
     * @param s the student
     * @return the one-line summary
     */
    private static String format(Student s) {
        return s.id() + "  " + s.name() + " <" + s.email() + ">";
    }

    /**
     * Formats an event as {@code ID  STATUS  first to last  Title}. A scheduled event whose room is closed
     * during its time shows {@code SCHEDULED NEEDS_REPLAN}.
     *
     * @param e the event
     * @return the one-line summary
     */
    private String format(Event e) {
        String status = scheduling.needsReplan(e.id()) ? e.status() + " NEEDS_REPLAN" : e.status().toString();
        return e.id() + "  " + status + "  " + e.details().firstDay() + " to " + e.details().lastDay()
                + "  " + e.details().title();
    }

    /**
     * Formats features as a comma-separated list, or a dash if there are none.
     *
     * @param features the features
     * @return the display text
     */
    private static String formatFeatures(Set<RoomFeature> features) {
        return features.isEmpty() ? "-" : features.stream().map(Enum::name).collect(Collectors.joining(", "));
    }

    /**
     * Prompts for a line, treating end of input as an empty answer.
     *
     * @param label prompt text, without the trailing colon
     * @return the trimmed answer, or an empty string at end of input
     */
    private String promptOrEmpty(String label) {
        String line = prompt(label);
        return line == null ? "" : line;
    }

    /**
     * Prints a prompt and reads one line of input.
     *
     * @param label prompt text, without the trailing colon
     * @return the trimmed answer, or null at end of input
     * @throws UncheckedIOException if reading input fails
     */
    private String prompt(String label) {
        out.print(label + ": ");
        out.flush();
        try {
            String line = in.readLine();
            if (line == null) {
                return null;
            }
            // Input piped from a UTF-8 file or PowerShell can start with a byte-order mark; it is not operator text.
            return line.replace("﻿", "").trim();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
