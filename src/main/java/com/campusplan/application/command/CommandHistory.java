/*
 * CommandHistory.java
 *
 * Application-layer invoker for the Command pattern: runs every user change and keeps
 * the undo and redo stacks for the current session (FR-08).
 */
package com.campusplan.application.command;

import com.campusplan.domain.ValidationException;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Runs user changes and lets the organizer undo and redo them, most recent first.
 *
 * <ul>
 *   <li>Only commands that succeed are recorded. A command that throws leaves both stacks unchanged.</li>
 *   <li>Running a new command clears everything that could be redone.</li>
 *   <li>There is no limit on the number of changes kept, so at least 20 can always be undone.
 *       Commands keep references to immutable records, so each one costs very little memory.</li>
 *   <li>If an undo or redo fails to save, the command stays where it was, so it can be tried again.</li>
 *   <li>The history belongs to one session and is never saved. Every change, undo and redo is
 *       saved by the repositories as it happens, so quitting after an undo keeps the restored state.</li>
 * </ul>
 *
 * <p>Read-only operations, exports and seed loading never go through the history.
 */
public class CommandHistory {

    /** Changes that can be undone, most recent on top. */
    private final Deque<Command> undoStack = new ArrayDeque<>();

    /** Undone changes that can be redone, most recently undone on top. */
    private final Deque<Command> redoStack = new ArrayDeque<>();

    /**
     * Performs a change and records it so it can be undone. Clears the redo history.
     *
     * @param command the change to perform
     * @throws com.campusplan.domain.ValidationException     if the change breaks a rule; nothing is recorded
     * @throws com.campusplan.persistence.StorageException if the change cannot be saved; nothing is recorded
     */
    public void run(Command command) {
        Objects.requireNonNull(command, "command");
        command.execute();
        undoStack.push(command);
        redoStack.clear();
    }

    /**
     * Undoes the most recent change that has not been undone yet.
     *
     * @return the description of the change that was undone
     * @throws ValidationException                           if there is nothing to undo
     * @throws com.campusplan.persistence.StorageException if the restored state cannot be saved; the change stays undoable
     */
    public String undo() {
        Command command = undoStack.peek();
        if (command == null) {
            throw new ValidationException("Nothing to undo.");
        }
        command.undo();
        undoStack.pop();
        redoStack.push(command);
        return command.describe();
    }

    /**
     * Performs the most recently undone change again.
     *
     * @return the description of the change that was redone
     * @throws ValidationException                           if there is nothing to redo
     * @throws com.campusplan.persistence.StorageException if the change cannot be saved; it stays redoable
     */
    public String redo() {
        Command command = redoStack.peek();
        if (command == null) {
            throw new ValidationException("Nothing to redo.");
        }
        command.execute();
        redoStack.pop();
        undoStack.push(command);
        return command.describe();
    }

    /**
     * Whether there is a change to undo.
     *
     * @return true if {@link #undo()} would not report "Nothing to undo."
     */
    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    /**
     * Whether there is an undone change to redo.
     *
     * @return true if {@link #redo()} would not report "Nothing to redo."
     */
    public boolean canRedo() {
        return !redoStack.isEmpty();
    }
}
