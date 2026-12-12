package com.emitracker.domain.repository;

import java.util.Objects;
import java.util.UUID;

/** A registered person. The password is only ever stored as a hash. */
public record User(UUID id, String email, String name, String passwordHash) {

    public User {
        Objects.requireNonNull(id, "id must not be null");
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        Objects.requireNonNull(passwordHash, "passwordHash must not be null");
    }
}
