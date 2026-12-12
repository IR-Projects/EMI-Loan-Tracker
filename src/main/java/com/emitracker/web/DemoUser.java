package com.emitracker.web;

import com.emitracker.domain.repository.User;
import com.emitracker.domain.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * The user every page acts as. There is no login yet: this finds (or creates) one fixed user.
 * A real authentication step would replace this class and nothing else in the pages.
 */
@Component
public class DemoUser {

    private static final String EMAIL = "demo@emitracker.local";

    private final UserRepository users;

    public DemoUser(UserRepository users) {
        this.users = users;
    }

    public synchronized UUID id() {
        return users.findByEmail(EMAIL)
                .orElseGet(() -> {
                    User user = new User(UUID.randomUUID(), EMAIL, "Demo user", "no-login");
                    users.save(user);
                    return user;
                })
                .id();
    }
}
