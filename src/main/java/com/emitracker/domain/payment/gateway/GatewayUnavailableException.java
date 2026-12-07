package com.emitracker.domain.payment.gateway;

/** A temporary failure (timeout, 5xx, overloaded). Retrying later may succeed. */
public class GatewayUnavailableException extends GatewayException {

    public GatewayUnavailableException(String message) {
        super(message);
    }

    public GatewayUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
