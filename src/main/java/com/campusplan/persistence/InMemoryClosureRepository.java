/*
 * InMemoryClosureRepository.java
 *
 * Persistence-layer implementation of ClosureRepository that keeps closures
 * in memory for the lifetime of the application.
 */
package com.campusplan.persistence;

import com.campusplan.domain.RoomClosures;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Closure storage backed by a map; contents are lost when the application exits. */
public class InMemoryClosureRepository implements ClosureRepository {

    /** Closures keyed by room ID; insertion order is kept so listings are stable. */
    private final Map<String, RoomClosures> closures = new LinkedHashMap<>();

    /** {@inheritDoc} */
    @Override
    public List<RoomClosures> findAll() {
        return List.copyOf(closures.values());
    }

    /** {@inheritDoc} */
    @Override
    public Optional<RoomClosures> findByRoomId(String roomId) {
        return Optional.ofNullable(closures.get(roomId));
    }

    /** {@inheritDoc} */
    @Override
    public void save(RoomClosures entry) {
        closures.put(entry.roomId(), entry);
    }

    /** {@inheritDoc} */
    @Override
    public void delete(String roomId) {
        closures.remove(roomId);
    }
}
