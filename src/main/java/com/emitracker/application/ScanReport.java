package com.emitracker.application;

import java.util.List;

/** What one run of the daily scan did. */
public record ScanReport(int loansChecked, int feesPosted, int statusChanges, List<String> errors) {

    public int failures() {
        return errors.size();
    }
}
