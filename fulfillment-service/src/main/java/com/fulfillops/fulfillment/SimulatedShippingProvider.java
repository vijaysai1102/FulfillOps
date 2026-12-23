package com.fulfillops.fulfillment;

import java.util.UUID;
import org.springframework.stereotype.Component;

/** Deterministic stand-in for a carrier. No external system is contacted. */
@Component
public class SimulatedShippingProvider implements ShippingProvider {

    /** Orders to this postal code are always refused, which makes carrier failures reproducible. */
    static final String UNDELIVERABLE_POSTAL_CODE = "00000";
    private static final String CARRIER = "Simulated Carrier";
    private static final int REFERENCE_LENGTH = 16;

    @Override
    public CarrierBooking book(UUID shipmentId, ShippingAddress address) throws CarrierRejectedException {
        if (UNDELIVERABLE_POSTAL_CODE.equals(address.postalCode())) {
            throw new CarrierRejectedException("The carrier does not deliver to postal code " + address.postalCode());
        }
        String reference = shipmentId.toString().replace("-", "").substring(0, REFERENCE_LENGTH).toUpperCase();
        return new CarrierBooking(CARRIER, "SIM" + reference);
    }
}
