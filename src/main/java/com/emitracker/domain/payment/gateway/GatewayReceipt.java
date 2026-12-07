package com.emitracker.domain.payment.gateway;

/** Proof from the provider that a charge went through. */
public record GatewayReceipt(String providerReference) {
}
