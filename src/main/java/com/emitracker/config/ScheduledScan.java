package com.emitracker.config;

import com.emitracker.application.DueDateScanner;
import com.emitracker.application.ScanReport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/** Runs the daily scan at 06:00 (change with {@code emi.scan.cron}). */
@Component
public class ScheduledScan {

    private static final Logger log = LoggerFactory.getLogger(ScheduledScan.class);

    private final DueDateScanner scanner;
    private final Clock clock;

    public ScheduledScan(DueDateScanner scanner, Clock clock) {
        this.scanner = scanner;
        this.clock = clock;
    }

    @Scheduled(cron = "${emi.scan.cron:0 0 6 * * *}")
    public void run() {
        ScanReport report = scanner.scan(LocalDate.now(clock));
        log.info("Daily scan: {} loans, {} fees posted, {} status changes, {} failures",
                report.loansChecked(), report.feesPosted(), report.statusChanges(), report.failures());
    }
}
