package com.emitracker.domain.repository;

import com.emitracker.domain.schedule.Schedule;

import java.util.Optional;
import java.util.UUID;

/** Stores the amortization schedule of each loan (one row per installment). */
public interface ScheduleRepository {

    /** Saves the schedule, replacing any schedule the loan already had. */
    void save(Schedule schedule);

    Optional<Schedule> findByLoanId(UUID loanId);
}
