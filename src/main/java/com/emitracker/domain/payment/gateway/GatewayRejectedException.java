package com.emitracker.domain.payment.gateway;

/** The provider understood the request and said no (declined, invalid). Retrying will not help. */
public class GatewayRejectedException extends GatewayException {

    public GatewayRejectedException(String message) {
        super(message);
    }
}
