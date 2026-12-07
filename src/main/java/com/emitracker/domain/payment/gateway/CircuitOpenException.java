package com.emitracker.domain.payment.gateway;

/** The circuit breaker is open: calls are refused immediately without contacting the provider. */
public class CircuitOpenException extends GatewayUnavailableException {

    public CircuitOpenException(String message) {
        super(message);
    }
}
