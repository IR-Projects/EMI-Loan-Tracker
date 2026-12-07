package com.emitracker.domain.payment.gateway;

import com.emitracker.domain.Money;

/**
 * Our own view of "something that can take a card payment". The rest of the system depends on
 * this interface only, never on a provider's SDK, so providers can be swapped and faked in tests.
 */
public interface PaymentGateway {

    /**
     * Asks the provider to charge {@code amount}.
     *
     * <p>The idempotency key must be the same on every retry of the same payment, so a retry
     * after a lost response cannot charge the customer twice.
     *
     * @throws GatewayUnavailableException temporary failure; trying again may work
     * @throws GatewayRejectedException    the provider refused; trying again will not help
     */
    GatewayReceipt charge(String idempotencyKey, Money amount);
}
