package com.retailhigh.exception;

import org.springframework.http.HttpStatusCode;

public class UnprocessableEntityException extends ApiException {

    public UnprocessableEntityException(String errorCode, String message) {
        super(HttpStatusCode.valueOf(422), errorCode, message);
    }
}
