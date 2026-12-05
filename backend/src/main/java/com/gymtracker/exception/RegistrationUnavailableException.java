package com.gymtracker.exception;

public class RegistrationUnavailableException extends RuntimeException {
    public RegistrationUnavailableException() {
        super("Registration is temporarily unavailable");
    }
}
