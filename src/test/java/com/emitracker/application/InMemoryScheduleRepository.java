package com.emitracker.application;

import com.emitracker.domain.repository.ScheduleRepository;
import com.emitracker.domain.schedule.Schedule;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Test double for {@link ScheduleRepository}. */
class InMemoryScheduleRepository implements ScheduleRepository {

    private final Map<UUID, Schedule> schedules = new HashMap<>();

    @Override
    public void save(Schedule schedule) {
        schedules.put(schedule.getLoanId(), schedule);
    }

    @Override
    public Optional<Schedule> findByLoanId(UUID loanId) {
        return Optional.ofNullable(schedules.get(loanId));
    }
}
