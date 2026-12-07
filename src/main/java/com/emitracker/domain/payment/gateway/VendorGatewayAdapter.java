package com.emitracker.domain.payment.gateway;

import com.emitracker.domain.Money;

import java.util.Objects;

/**
 * Adapter: makes a provider's client look like our {@link PaymentGateway}.
 *
 * <p>Its main job is translation. Provider details (HTTP codes, raw numbers) go in; our own
 * types and our own two kinds of failure come out:
 * <ul>
 *   <li>2xx: success;</li>
 *   <li>408, 429 and 5xx, or the client itself throwing: {@link GatewayUnavailableException}
 *       (worth retrying);</li>
 *   <li>any other 4xx: {@link GatewayRejectedException} (not worth retrying).</li>
 * </ul>
 */
public final class VendorGatewayAdapter implements PaymentGateway {

    private final VendorGatewayClient client;

    public VendorGatewayAdapter(VendorGatewayClient client) {
        this.client = Objects.requireNonNull(client, "client must not be null");
    }

    @Override
    public GatewayReceipt charge(String idempotencyKey, Money amount) {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        Objects.requireNonNull(amount, "amount must not be null");

        VendorGatewayClient.VendorResponse response;
        try {
            response = client.submit(idempotencyKey, amount.minorUnits(), amount.currency().getCurrencyCode());
        } catch (RuntimeException e) {
            throw new GatewayUnavailableException("provider call failed: " + e.getMessage(), e);
        }

        int status = response.httpStatus();
        if (status >= 200 && status < 300) {
            return new GatewayReceipt(response.transactionId());
        }
        if (status == 408 || status == 429 || status >= 500) {
            throw new GatewayUnavailableException("provider returned HTTP " + status);
        }
        throw new GatewayRejectedException("provider rejected the charge with HTTP " + status);
    }
}
