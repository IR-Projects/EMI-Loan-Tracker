package com.emitracker.domain.repository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository {

    void save(User user);

    Optional<User> findById(UUID id);

    /** Emails are compared in lower case. */
    Optional<User> findByEmail(String email);
}
