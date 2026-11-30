/*
 * CommandHistoryTest.java
 *
 * Unit tests for CommandHistory (FR-08): undo and redo order, a new change clearing redo,
 * at least 20 operations, and failed commands, undos and redos leaving the history as it was.
 */
package com.campusplan.application.command;

import com.campusplan.domain.ValidationException;
import com.campusplan.persistence.StorageException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link CommandHistory} driven by simple commands that append to and remove from a list. */
class CommandHistoryTest {

    /** History under test. */
    private final CommandHistory history = new CommandHistory();

    /** The state the commands change: the items added so far, in order. */
    private final List<String> items = new ArrayList<>();

    /** A command that appends an item, and removes it again on undo. Can be told to fail. */
    private final class AddItem implements Command {

        /** The item to add. */
        private final String item;

        /** How many more calls to {@link #execute()} should fail before one succeeds. */
        private int executeFailures;

        /** How many more calls to {@link #undo()} should fail before one succeeds. */
        private int undoFailures;

        /**
         * Creates the command.
         *
         * @param item the item to add
         */
        AddItem(String item) {
            this.item = item;
        }

        @Override
        public void execute() {
            if (executeFailures > 0) {
                executeFailures--;
                throw new StorageException("Disk full.");
            }
            items.add(item);
        }

        @Override
        public void undo() {
            if (undoFailures > 0) {
                undoFailures--;
                throw new StorageException("Disk full.");
            }
            items.remove(items.size() - 1);
        }

        @Override
        public String describe() {
            return "Add " + item;
        }
    }

    @Test
    @DisplayName("Given an empty history, when a command is run, then it is performed and can be undone but not redone")
    void runPerformsAndRecords() {
        assertFalse(history.canUndo());

        history.run(new AddItem("a"));

        assertEquals(List.of("a"), items);
        assertTrue(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test
    @DisplayName("Given two changes, when undone, then the latest is undone first and its description is returned")
    void undoRestoresMostRecentFirst() {
        history.run(new AddItem("a"));
        history.run(new AddItem("b"));

        assertEquals("Add b", history.undo());
        assertEquals(List.of("a"), items);
        assertEquals("Add a", history.undo());
        assertEquals(List.of(), items);
        assertFalse(history.canUndo());
        assertTrue(history.canRedo());
    }

    @Test
    @DisplayName("Given undone changes, when redone, then they are performed again in their original order and can be undone again")
    void redoAfterUndo() {
        history.run(new AddItem("a"));
        history.run(new AddItem("b"));
        history.undo();
        history.undo();

        assertEquals("Add a", history.redo());
        assertEquals("Add b", history.redo());

        assertEquals(List.of("a", "b"), items);
        assertFalse(history.canRedo());
        assertEquals("Add b", history.undo());
    }

    @Test
    @DisplayName("Given an undone change, when a new change is run, then nothing can be redone")
    void newChangeAfterUndoClearsRedo() {
        history.run(new AddItem("a"));
        history.run(new AddItem("b"));
        history.undo();

        history.run(new AddItem("c"));

        assertFalse(history.canRedo());
        ValidationException e = assertThrows(ValidationException.class, history::redo);
        assertEquals("Nothing to redo.", e.getMessage());
        assertEquals(List.of("a", "c"), items);
    }

    @Test
    @DisplayName("Given 25 changes, when all are undone and then all redone, then each step restores the state exactly (at least 20 operations)")
    void undoesAndRedoesAtLeastTwentyOperations() {
        List<List<String>> states = new ArrayList<>();
        states.add(List.copyOf(items));
        for (int i = 1; i <= 25; i++) {
            history.run(new AddItem("item" + i));
            states.add(List.copyOf(items));
        }

        for (int i = 25; i >= 1; i--) {
            assertEquals("Add item" + i, history.undo());
            assertEquals(states.get(i - 1), items);
        }
        assertFalse(history.canUndo());

        for (int i = 1; i <= 25; i++) {
            assertEquals("Add item" + i, history.redo());
            assertEquals(states.get(i), items);
        }
        assertFalse(history.canRedo());
    }

    @Test
    @DisplayName("Given a command that fails, when it is run, then the error is passed on and the command is not recorded")
    void failedCommandIsNotRecorded() {
        history.run(new AddItem("a"));
        history.undo();
        AddItem failing = new AddItem("b");
        failing.executeFailures = 1;

        assertThrows(StorageException.class, () -> history.run(failing));

        assertEquals(List.of(), items);
        assertFalse(history.canUndo());
        // A failed change is not a new change, so what was undone can still be redone.
        assertTrue(history.canRedo());
        assertEquals("Add a", history.redo());
    }

    @Test
    @DisplayName("Given an empty history, when undo or redo is chosen, then it is rejected with Nothing to undo. or Nothing to redo.")
    void nothingToUndoOrRedo() {
        assertEquals("Nothing to undo.", assertThrows(ValidationException.class, history::undo).getMessage());
        assertEquals("Nothing to redo.", assertThrows(ValidationException.class, history::redo).getMessage());
    }

    @Test
    @DisplayName("Given an undo that fails to save, when it is retried, then the change is still undoable and the retry succeeds")
    void failedUndoStaysUndoable() {
        AddItem add = new AddItem("a");
        history.run(add);
        add.undoFailures = 1;

        assertThrows(StorageException.class, history::undo);

        assertEquals(List.of("a"), items);
        assertTrue(history.canUndo());
        assertFalse(history.canRedo());
        assertEquals("Add a", history.undo());
        assertEquals(List.of(), items);
    }

    @Test
    @DisplayName("Given a redo that fails to save, when it is retried, then the change is still redoable and the retry succeeds")
    void failedRedoStaysRedoable() {
        AddItem add = new AddItem("a");
        history.run(add);
        history.undo();
        add.executeFailures = 1;

        assertThrows(StorageException.class, history::redo);

        assertEquals(List.of(), items);
        assertFalse(history.canUndo());
        assertTrue(history.canRedo());
        assertEquals("Add a", history.redo());
        assertEquals(List.of("a"), items);
    }
}
