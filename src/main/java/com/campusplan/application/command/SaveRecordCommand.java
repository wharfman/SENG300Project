/*
 * SaveRecordCommand.java
 *
 * Application-layer concrete command: stores one record and, on undo, puts back
 * the record it replaced or removes it if it was new (FR-08).
 */
package com.campusplan.application.command;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Creates or replaces one record. Records are immutable, so the command simply keeps the
 * record from before the change and the one after it.
 *
 * <p>A scheduled event's room reservation is part of the event record, so scheduling or
 * cancelling an event and its reservation are undone together by a single command.
 *
 * @param <T> the record type, such as {@link com.campusplan.domain.Student}
 */
public final class SaveRecordCommand<T> implements Command {

    /** Shown to the organizer when the change is undone or redone. */
    private final String description;

    /** The stored record before the change, or null if the change creates it. */
    private final T before;

    /** The record the change stores. */
    private final T after;

    /** Stores a record, replacing the one with the same ID. */
    private final Consumer<T> save;

    /** Removes a record; only used to undo a creation. */
    private final Consumer<T> delete;

    /**
     * Creates a command.
     *
     * @param description what the change does
     * @param before      the stored record, or null if there is none
     * @param after       the record to store
     * @param save        stores a record
     * @param delete      removes a record
     */
    private SaveRecordCommand(String description, T before, T after, Consumer<T> save, Consumer<T> delete) {
        this.description = Objects.requireNonNull(description, "description");
        this.before = before;
        this.after = Objects.requireNonNull(after, "after");
        this.save = Objects.requireNonNull(save, "save");
        this.delete = delete;
    }

    /**
     * A command that adds a new record; undoing it removes the record again.
     *
     * @param description what the change does, such as {@code "Add student S013 Farah Haddad"}
     * @param created     the new record
     * @param save        stores a record
     * @param delete      removes a record
     * @param <T>         the record type
     * @return the command, not yet run
     */
    public static <T> SaveRecordCommand<T> create(String description, T created, Consumer<T> save, Consumer<T> delete) {
        return new SaveRecordCommand<>(description, null, created, save, Objects.requireNonNull(delete, "delete"));
    }

    /**
     * A command that replaces a stored record; undoing it stores the old record again.
     *
     * @param description what the change does, such as {@code "Edit student S013"}
     * @param before      the record currently stored
     * @param after       the record to store in its place, with the same ID
     * @param save        stores a record
     * @param <T>         the record type
     * @return the command, not yet run
     */
    public static <T> SaveRecordCommand<T> replace(String description, T before, T after, Consumer<T> save) {
        return new SaveRecordCommand<>(description, Objects.requireNonNull(before, "before"), after, save, null);
    }

    /** Stores the new record. */
    @Override
    public void execute() {
        save.accept(after);
    }

    /** Stores the previous record again, or removes the new one if there was none. */
    @Override
    public void undo() {
        if (before == null) {
            delete.accept(after);
        } else {
            save.accept(before);
        }
    }

    /** {@inheritDoc} */
    @Override
    public String describe() {
        return description;
    }
}
