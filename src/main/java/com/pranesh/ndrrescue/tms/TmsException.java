package com.pranesh.ndrrescue.tms;

/** Thrown when the TMS still fails after every retry. */
public class TmsException extends Exception {

    private final int status;

    public TmsException(int status, String message) {
        super(message);
        this.status = status;
    }

    /** HTTP status of the last attempt, or -1 if it never answered. */
    public int getStatus() {
        return status;
    }
}
