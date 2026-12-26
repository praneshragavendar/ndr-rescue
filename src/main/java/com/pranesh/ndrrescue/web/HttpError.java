package com.pranesh.ndrrescue.web;

/** Ends a request with an HTTP error status and a short message. */
public class HttpError extends RuntimeException {

    public final int status;

    public HttpError(int status, String message) {
        super(message);
        this.status = status;
    }
}
