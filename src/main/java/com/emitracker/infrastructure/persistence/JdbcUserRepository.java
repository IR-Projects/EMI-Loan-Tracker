package com.emitracker.infrastructure.persistence;

import com.emitracker.domain.repository.User;
import com.emitracker.domain.repository.UserRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<User> MAPPER = (rs, rowNum) -> new User(
            rs.getObject("id", UUID.class),
            rs.getString("email"),
            rs.getString("name"),
            rs.getString("password_hash"));

    private final JdbcTemplate jdbc;

    public JdbcUserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(User user) {
        jdbc.update("INSERT INTO users (id, email, name, password_hash) VALUES (?, ?, ?, ?)",
                user.id(), user.email().toLowerCase(Locale.ROOT), user.name(), user.passwordHash());
    }

    @Override
    public Optional<User> findById(UUID id) {
        return jdbc.query("SELECT id, email, name, password_hash FROM users WHERE id = ?", MAPPER, id)
                .stream().findFirst();
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return jdbc.query("SELECT id, email, name, password_hash FROM users WHERE email = ?",
                        MAPPER, email.toLowerCase(Locale.ROOT))
                .stream().findFirst();
    }
}
