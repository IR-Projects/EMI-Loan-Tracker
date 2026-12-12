package com.emitracker.application;

/** The loan does not exist or belongs to someone else (both look the same on purpose). */
public class LoanNotFoundException extends RuntimeException {

    public LoanNotFoundException(String message) {
        super(message);
    }
}
