package com.emitracker.domain.payment.gateway;

/** Base for every failure of a payment gateway call. */
public abstract class GatewayException extends RuntimeException {

    protected GatewayException(String message) {
        super(message);
    }

    protected GatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
