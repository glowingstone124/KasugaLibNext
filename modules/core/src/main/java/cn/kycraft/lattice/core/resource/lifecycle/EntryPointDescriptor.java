package cn.kycraft.lattice.core.resource.lifecycle;

import java.util.Objects;
import java.util.Set;

/**
 * Declares when and where a resource consumer participates in a generation.
 *
 * @param id identifier used to route resources to this consumer
 * @param inputTypes accepted resource types, or an empty set to accept any type
 * @param events lifecycle events supported by the consumer
 * @param sides concrete supported sides; declare client, server or none individually instead of
 * {@link LogicalSide#BOTH}
 * @param dependencies consumer IDs that must be active and prepared first in the same invocation
 * @param reloadable whether the consumer can participate in {@link ResourceEvent#RESOURCE_RELOAD}
 */
public record EntryPointDescriptor(String id, Set<String> inputTypes, Set<ResourceEvent> events,
                                   Set<LogicalSide> sides, Set<String> dependencies, boolean reloadable) {
    /**
     * Copies the supported input types, events, concrete sides, and dependency IDs into
     * immutable sets before the descriptor is used for registration.
     *
     * @param id entry-point identifier for resource routes and dependencies
     * @param inputTypes accepted type IDs, or an empty set to accept all
     * @param events lifecycle events handled by this entry point
     * @param sides supported concrete sides
     * @param dependencies IDs of consumers that must prepare first
     * @param reloadable whether resource-reload invocations may include this consumer
     * @throws NullPointerException if the ID, any set or any set element is null
     * @throws IllegalArgumentException if the sides include {@link LogicalSide#BOTH}
     */
    public EntryPointDescriptor {
        Objects.requireNonNull(id); inputTypes = Set.copyOf(inputTypes); events = Set.copyOf(events);
        sides = Set.copyOf(sides); dependencies = Set.copyOf(dependencies);
        if (sides.contains(LogicalSide.BOTH)) throw new IllegalArgumentException("Declare concrete supported sides");
    }
}
