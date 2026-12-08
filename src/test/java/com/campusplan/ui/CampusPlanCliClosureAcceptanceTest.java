/*
 * CampusPlanCliClosureAcceptanceTest.java
 *
 * Acceptance tests for room closures (CR-01) driven through the CLI menu over a copy
 * of the data file saved by the P2 release.
 */
package com.campusplan.ui;

import com.campusplan.application.AvailabilityService;
import com.campusplan.application.ClosureService;
import com.campusplan.application.EventService;
import com.campusplan.application.RoomService;
import com.campusplan.application.SeedLoader;
import com.campusplan.application.StudentService;
import com.campusplan.application.command.CommandHistory;
import com.campusplan.application.scheduling.SchedulingService;
import com.campusplan.persistence.JsonDataStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Closure scenarios from UC-14 and UC-15 over the retained P2 file, where E001 Capstone project meeting is
 * SCHEDULED in R01 Maple Hall 101 on 2026-11-02 13:00-15:00 with S001 and S002 ACCEPTED and S004 PENDING,
 * and E003 is SCHEDULED in R02.
 */
class CampusPlanCliClosureAcceptanceTest {

    /** Input that closes R01 over the second half of E001. */
    private static final List<String> CLOSE_R01 = List.of("21", "R01", "2026-11-02", "14:00", "16:00");

    /** Fresh temporary folder for each test, deleted afterwards. */
    @TempDir
    Path dir;

    /** Copies the retained P2 file into {@link #dir} as the data file. */
    @BeforeEach
    void copyP2File() throws IOException {
        Files.copy(Path.of("sample-data", "campusplan-p2.json"), dir.resolve("campusplan.json"));
    }

    /**
     * Opens the data file, types each line into the CLI, and returns everything it printed. Every service shares
     * one history, as in {@code Main}. Running this twice is a restart.
     *
     * @param lines operator input, one entry per prompt, without the final 0 to quit
     * @return the complete CLI output
     */
    private String session(List<String> lines) {
        JsonDataStore store = JsonDataStore.open(dir.resolve("campusplan.json"), List.of());
        CommandHistory history = new CommandHistory();
        StudentService students = new StudentService(store.students(), history);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        BufferedReader in = new BufferedReader(new StringReader(String.join("\n", lines) + "\n0\n"));
        new CampusPlanCli(students, new RoomService(store.rooms()),
                new AvailabilityService(store.availability(), students, store.events(), history),
                new EventService(store.events(), students, history),
                new SchedulingService(store.events(), store.rooms(), store.availability(), store.closures(), history),
                new ClosureService(store.closures(), store.rooms(), store.events(), history),
                SeedLoader.NONE, history, in, new PrintStream(bytes, true, StandardCharsets.UTF_8)).run();
        return bytes.toString(StandardCharsets.UTF_8);
    }

    /**
     * Joins input lists into one session's input.
     *
     * @param parts input lines in order
     * @return the combined lines
     */
    @SafeVarargs
    private static List<String> input(List<String>... parts) {
        return Arrays.stream(parts).flatMap(List::stream).toList();
    }

    /**
     * The output printed from the last occurrence of {@code marker} up to the next menu.
     *
     * @param output complete CLI output
     * @param marker text known to appear
     * @return the output from the last {@code marker} to the following menu
     */
    private static String after(String output, String marker) {
        String rest = output.substring(output.lastIndexOf(marker));
        int menu = rest.indexOf("CampusPlan\n");
        return menu < 0 ? rest : rest.substring(0, menu);
    }

    /**
     * Every event list printed by option 13, in order.
     *
     * @param output complete CLI output
     * @return the text of each list, up to the following menu
     */
    private static List<String> eventLists(String output) {
        List<String> lists = new ArrayList<>();
        String[] parts = output.split(Pattern.quote("Status (DRAFT, SCHEDULED, CANCELLED, blank for all): "));
        for (int i = 1; i < parts.length; i++) {
            int menu = parts[i].indexOf("CampusPlan\n");
            lists.add(menu < 0 ? parts[i] : parts[i].substring(0, menu));
        }
        return lists;
    }

    @Test
    @DisplayName("Given the main menu, when it is shown, then it offers closures as options 21 to 23")
    void menuOffersClosures() {
        String output = session(List.of());

        assertTrue(output.contains("21. Add room closure"));
        assertTrue(output.contains("22. Remove room closure"));
        assertTrue(output.contains("23. List room closures"));
    }

    @Test
    @DisplayName("AC-14.1, AC-15.1: Given the P2 data, when R01 is closed 14:00-16:00, then the closure is confirmed and E001 is named as needing a replan")
    void addingClosureNamesAffectedEvents() {
        String output = session(CLOSE_R01);

        assertTrue(output.contains("Closed R01 Maple Hall 101 on 2026-11-02 14:00-16:00."), output);
        assertTrue(output.contains("Needs replan: E001 Capstone project meeting (R01, 2026-11-02 13:00-15:00)"), output);
    }

    @Test
    @DisplayName("Given the P2 data, when R05 is closed on a day with no events, then no scheduled events are affected")
    void closureWithNoAffectedEvents() {
        String output = session(List.of("21", "R05", "2026-11-20", "09:00", "10:00"));

        assertTrue(output.contains("No scheduled events are affected."), output);
    }

    @Test
    @DisplayName("AC-15.2, AC-15.3: Given R01 closed over E001, when events are listed and E001 is viewed, then E001 is SCHEDULED NEEDS_REPLAN with its room, time and responses unchanged, and E003 is not flagged")
    void flaggedEventIsShown() {
        String output = session(input(CLOSE_R01, List.of("13", "", "", "12", "E001")));

        String list = eventLists(output).get(0);
        assertTrue(list.contains("E001  SCHEDULED NEEDS_REPLAN  "), list);
        assertTrue(list.contains("E003  SCHEDULED  "), list);
        String view = after(output, "ID:                 E001");
        assertTrue(view.contains("Status:             SCHEDULED"), view);
        assertTrue(view.contains("Room and time:      R01 Maple Hall 101, 2026-11-02 13:00-15:00"), view);
        assertTrue(view.contains("Needs replan:       R01 is closed 14:00-16:00 on 2026-11-02."), view);
        assertTrue(view.contains("Accepted: 2"), view);
    }

    @Test
    @DisplayName("UC-15 2a: Given R01 closed over E001, when events are filtered by SCHEDULED, then E001 is still listed")
    void statusFilterIncludesFlaggedEvents() {
        String output = session(input(CLOSE_R01, List.of("13", "", "SCHEDULED")));

        assertTrue(eventLists(output).get(0).contains("E001  SCHEDULED NEEDS_REPLAN  "), output);
    }

    @Test
    @DisplayName("AC-15.11, AC-15.12: Given R01 closed over E001, when S004 accepts, then it is rejected; when S001 declines, then it is saved")
    void closureBlocksAcceptanceOnly() {
        String output = session(input(CLOSE_R01, List.of(
                "17", "E001", "S004", "ACCEPTED",
                "17", "E001", "S001", "DECLINED",
                "12", "E001")));

        assertTrue(output.contains("Error: Cannot accept event E001: R01 is closed 14:00-16:00 on 2026-11-02."), output);
        String view = after(output, "ID:                 E001");
        assertTrue(view.contains("Accepted: 1"), view);
        assertTrue(view.contains("Declined: 2"), view);
    }

    @Test
    @DisplayName("AC-14.2, AC-14.6, AC-14.7, AC-14.8: Given the closure prompts, when a duplicate, a missing closure, an unknown room or an off-boundary time is entered, then an error is shown and nothing is saved")
    void invalidClosuresAreRejected() throws IOException {
        String output = session(input(CLOSE_R01, List.of(
                "21", "R01", "2026-11-02", "14:00", "16:00",
                "22", "R01", "2026-11-02", "14:00", "15:00",
                "21", "R99",
                "21", "R01", "2026-11-02", "14:15", "16:00",
                "23")));

        assertTrue(output.contains("Error: R01 is already closed on 2026-11-02 14:00-16:00."), output);
        assertTrue(output.contains("Error: R01 has no closure on 2026-11-02 14:00-15:00."), output);
        assertTrue(output.contains("Error: No room with ID R99."), output);
        assertTrue(output.contains("Error: Times must be on a 30-minute boundary, such as 09:00 or 09:30."), output);
        String list = after(output, "Choose an option: R01 Maple Hall 101");
        assertEquals(1, list.split("R01 Maple Hall 101  2026-11-02", -1).length - 1, list);
    }

    @Test
    @DisplayName("AC-14.9, AC-14.10: Given closures in R02 and R01, when they are listed, then they are by room with the events each affects; with none, then 'No room closures.'")
    void listsClosures() {
        String output = session(input(List.of("23"), CLOSE_R01, List.of(
                "21", "R02", "2026-11-20", "09:00", "10:00",
                "23")));

        assertTrue(output.contains("No room closures."), output);
        String list = after(output, "Choose an option: R01 Maple Hall 101");
        assertTrue(list.contains("R01 Maple Hall 101  2026-11-02 14:00-16:00"), list);
        assertTrue(list.contains("  Needs replan: E001 Capstone project meeting (R01, 2026-11-02 13:00-15:00)"), list);
        assertTrue(list.indexOf("R02 Maple Hall 204  2026-11-20 09:00-10:00") > list.indexOf("R01"), list);
    }

    @Test
    @DisplayName("AC-15.6: Given two closures over E001, when one is removed, then E001 stays flagged; when the other is removed, then it is named as no longer needing a replan")
    void removingLastClosureClearsFlag() {
        String output = session(input(CLOSE_R01, List.of(
                "21", "R01", "2026-11-02", "13:00", "14:00",
                "22", "R01", "2026-11-02", "14:00", "16:00",
                "13", "", "",
                "22", "R01", "2026-11-02", "13:00", "14:00",
                "13", "", "")));

        String firstRemove = after(output, "Reopened R01 Maple Hall 101 on 2026-11-02 14:00-16:00.");
        assertFalse(firstRemove.contains("No longer needs replan"), firstRemove);
        String secondRemove = after(output, "Reopened R01 Maple Hall 101 on 2026-11-02 13:00-14:00.");
        assertTrue(secondRemove.contains("No longer needs replan: E001 Capstone project meeting"), secondRemove);
        List<String> lists = eventLists(output);
        assertTrue(lists.get(0).contains("E001  SCHEDULED NEEDS_REPLAN  "), lists.get(0));
        assertTrue(lists.get(1).contains("E001  SCHEDULED  "), lists.get(1));
    }

    @Test
    @DisplayName("AC-15.13: Given R01 closed over E001, when E001's roster is exported, then S001 and S002 are still ACCEPTED in the CSV")
    void rosterOfFlaggedEventKeepsResponses() throws IOException {
        Path csv = dir.resolve("roster.csv");

        String output = session(input(CLOSE_R01, List.of("18", "E001", csv.toString())));

        assertTrue(output.contains("Event roster exported successfully."), output);
        List<String> rows = Files.readAllLines(csv, StandardCharsets.UTF_8);
        assertTrue(rows.stream().anyMatch(r -> r.startsWith("S001,") && r.endsWith(",ACCEPTED")), rows.toString());
        assertTrue(rows.stream().anyMatch(r -> r.startsWith("S002,") && r.endsWith(",ACCEPTED")), rows.toString());
    }

    @Test
    @DisplayName("AC-15.7: Given E001 flagged, when it is cancelled, then it is CANCELLED and not flagged")
    void cancellingClearsFlag() {
        String output = session(input(CLOSE_R01, List.of("16", "E001", "YES", "13", "", "")));

        assertTrue(eventLists(output).get(0).contains("E001  CANCELLED  "), output);
    }

    @Test
    @DisplayName("AC-14.11, AC-15.15: Given a closure that flagged E001, when it is undone, then E001 is not flagged; when it is redone, then E001 is flagged again")
    void undoAndRedoClosure() {
        String output = session(input(CLOSE_R01, List.of("19", "13", "", "", "20", "13", "", "")));

        assertTrue(output.contains("Undone: Close R01 on 2026-11-02 14:00-16:00"), output);
        assertTrue(output.contains("Redone: Close R01 on 2026-11-02 14:00-16:00"), output);
        List<String> lists = eventLists(output);
        assertTrue(lists.get(0).contains("E001  SCHEDULED  "), lists.get(0));
        assertTrue(lists.get(1).contains("E001  SCHEDULED NEEDS_REPLAN  "), lists.get(1));
    }

    @Test
    @DisplayName("AC-14.13, AC-15.16: Given R01 closed over E001, when CampusPlan is restarted, then the closure is listed and E001 is still flagged")
    void closuresSurviveRestart() {
        session(CLOSE_R01);

        String output = session(List.of("23", "13", "", ""));

        assertTrue(output.contains("R01 Maple Hall 101  2026-11-02 14:00-16:00"), output);
        assertTrue(eventLists(output).get(0).contains("E001  SCHEDULED NEEDS_REPLAN  "), output);
    }
}
