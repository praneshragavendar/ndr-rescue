package com.pranesh.ndrrescue.tms;

public enum PincodeStatus {
    SERVICEABLE,
    NOT_SERVICEABLE,
    /** The TMS did not answer; the address write will be checked by the TMS anyway. */
    UNKNOWN
}
