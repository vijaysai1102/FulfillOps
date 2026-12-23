package com.fulfillops.order;

import com.fulfillops.common.error.ApiException;
import org.springframework.http.HttpStatus;

public class InvalidOrderTransitionException extends ApiException {

    public InvalidOrderTransitionException(String orderNumber, OrderStatus from, OrderStatus to) {
        super(HttpStatus.CONFLICT, "INVALID_ORDER_TRANSITION",
                "Order " + orderNumber + " cannot move from " + from + " to " + to);
    }
}
