/*
 * ClosureRepository.java
 *
 * Persistence-layer abstraction for storing and retrieving room closures,
 * so the application layer does not depend on how closures are stored.
 */
package com.campusplan.persistence;

import com.campusplan.domain.RoomClosures;

import java.util.List;
import java.util.Optional;

/** Storage for room closures, one {@link RoomClosures} per room. */
public interface ClosureRepository {

    /**
     * Returns the closures of every room that has any stored.
     *
     * @return an unmodifiable list of all stored closures, in storage order
     */
    List<RoomClosures> findAll();

    /**
     * Looks up a room's closures.
     *
     * @param roomId the exact room ID
     * @return the room's closures, or empty if none have been stored
     */
    Optional<RoomClosures> findByRoomId(String roomId);

    /**
     * Inserts the closures, or replaces the stored closures for the same room.
     *
     * @param closures the closures to store
     */
    void save(RoomClosures closures);

    /**
     * Removes the room's closures record, if any is stored. Only used to undo the creation of a record
     * (FR-08); removing one closure saves the record without it instead.
     *
     * @param roomId the exact room ID
     */
    void delete(String roomId);
}
