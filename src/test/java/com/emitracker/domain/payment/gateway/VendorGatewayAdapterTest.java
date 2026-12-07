package com.emitracker.domain.payment.gateway;

import com.emitracker.domain.Money;

import java.util.Currency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class VendorGatewayAdapterTest {

    private static final Money AMOUNT = Money.ofMinor(2_500, Currency.getInstance("TRY"));

    private VendorGatewayAdapter adapterReturning(int status) {
        return new VendorGatewayAdapter((ref, minor, cur) -> new VendorGatewayClient.VendorResponse(status, "tx-" + ref));
    }

    @Test
    void success_isTranslatedIntoOurReceipt() {
        GatewayReceipt receipt = adapterReturning(200).charge("k1", AMOUNT);

        assertEquals("tx-k1", receipt.providerReference());
    }

    @Test
    void anyTwoHundredRange_isSuccess() {
        assertEquals("tx-k1", adapterReturning(201).charge("k1", AMOUNT).providerReference());
    }

    @Test
    void ourTypesAreTranslatedToTheVendorsRawValues() {
        String[] seen = new String[1];
        VendorGatewayAdapter adapter = new VendorGatewayAdapter((ref, minor, cur) -> {
            seen[0] = ref + "/" + minor + "/" + cur;
            return new VendorGatewayClient.VendorResponse(200, "tx");
        });

        adapter.charge("k1", AMOUNT);

        assertEquals("k1/2500/TRY", seen[0]);
    }

    @Test
    void serverErrorsTimeoutsAndRateLimits_areTemporary() {
        for (int status : new int[] {500, 502, 503, 408, 429}) {
            assertThrows(GatewayUnavailableException.class, () -> adapterReturning(status).charge("k1", AMOUNT));
        }
    }

    @Test
    void otherClientErrors_areRejections() {
        for (int status : new int[] {400, 401, 402, 403, 404, 422}) {
            assertThrows(GatewayRejectedException.class, () -> adapterReturning(status).charge("k1", AMOUNT));
        }
    }

    @Test
    void theVendorClientThrowing_isTemporary() {
        VendorGatewayAdapter adapter = new VendorGatewayAdapter((ref, minor, cur) -> {
            throw new IllegalStateException("socket timeout");
        });

        assertThrows(GatewayUnavailableException.class, () -> adapter.charge("k1", AMOUNT));
    }
}
