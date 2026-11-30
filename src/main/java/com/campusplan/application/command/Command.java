/*
 * Command.java
 *
 * Application-layer abstraction for one reversible change made by the organizer,
 * so that undo and redo (FR-08) work the same way for every kind of change.
 */
package com.campusplan.application.command;

/**
 * One successful user change that can be undone and redone. Commands are run through
 * {@link CommandHistory#run}, never directly by the user interface.
 */
public interface Command {

    /**
     * Performs the change and saves it.
     *
     * @throws com.campusplan.domain.ValidationException     if the change breaks a rule; nothing is changed
     * @throws com.campusplan.persistence.StorageException if the change cannot be saved; nothing is changed
     */
    void execute();

    /**
     * Restores exactly the state from before {@link #execute()} and saves it.
     *
     * @throws com.campusplan.persistence.StorageException if the restored state cannot be saved; nothing is changed
     */
    void undo();

    /**
     * Describes the change for the organizer, for example {@code "Add student S013 Farah Haddad"}.
     *
     * @return the description
     */
    String describe();
}
