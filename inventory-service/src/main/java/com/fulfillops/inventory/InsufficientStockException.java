package com.fulfillops.inventory;

import com.fulfillops.common.error.ApiException;
import org.springframework.http.HttpStatus;

public class InsufficientStockException extends ApiException {

    public InsufficientStockException(String sku, int available, int reserved) {
        super(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK",
                "Stock of " + sku + " cannot go below zero (available " + available + ", reserved " + reserved + ")");
    }
}
