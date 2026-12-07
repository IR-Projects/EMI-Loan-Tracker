package com.emitracker.domain.payment.gateway;

/**
 * Stand-in for a payment provider's own client library, with its own shape: raw HTTP status,
 * amounts in a plain {@code long}, currency as a string. We do not control this interface, which
 * is exactly why {@link VendorGatewayAdapter} exists.
 */
public interface VendorGatewayClient {

    VendorResponse submit(String reference, long amountMinor, String currencyCode);

    record VendorResponse(int httpStatus, String transactionId) {
    }
}
