package com.pranesh.ndrrescue.store;

/** One line in a shipment's timeline. Details never hold phone numbers or full addresses. */
public class Event {

    public long at;
    public String type;
    public String detail;

    public Event() {
    }

    public Event(long at, String type, String detail) {
        this.at = at;
        this.type = type;
        this.detail = detail;
    }
}
