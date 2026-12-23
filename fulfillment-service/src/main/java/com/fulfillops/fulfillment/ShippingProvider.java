package com.fulfillops.fulfillment;

import java.util.UUID;

public interface ShippingProvider {

    CarrierBooking book(UUID shipmentId, ShippingAddress address) throws CarrierRejectedException;

    record CarrierBooking(String carrier, String trackingReference) {
    }

    class CarrierRejectedException extends Exception {

        public CarrierRejectedException(String message) {
            super(message);
        }
    }
}
