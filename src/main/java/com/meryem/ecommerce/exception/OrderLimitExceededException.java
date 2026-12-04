package com.meryem.ecommerce.exception;

public class OrderLimitExceededException extends RuntimeException {

    public OrderLimitExceededException(String message) {
        super(message);
    }
}
