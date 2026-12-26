package com.pranesh.ndrrescue.store;

/** What we read back to the customer and will write to the TMS once they say yes. */
public class Proposal {

    public static final String REATTEMPT = "reattempt";
    public static final String ADDRESS = "address_update";
    public static final String PREPAID = "prepaid";
    public static final String RTO = "rto";

    public String type;
    public String date;
    public String slot;
    public String line1;
    public String landmark;
    public String city;
    public String pincode;
    public String reason;
    public boolean notOrdered;

    public static Proposal reattempt(String date, String slot) {
        Proposal p = new Proposal();
        p.type = REATTEMPT;
        p.date = date;
        p.slot = slot;
        return p;
    }

    public static Proposal address(String line1, String landmark, String city, String pincode) {
        Proposal p = new Proposal();
        p.type = ADDRESS;
        p.line1 = line1;
        p.landmark = landmark;
        p.city = city;
        p.pincode = pincode;
        return p;
    }

    public static Proposal prepaid() {
        Proposal p = new Proposal();
        p.type = PREPAID;
        return p;
    }

    public static Proposal rto(boolean notOrdered) {
        Proposal p = new Proposal();
        p.type = RTO;
        p.notOrdered = notOrdered;
        p.reason = notOrdered ? "Customer says not ordered" : "Customer does not want the order";
        return p;
    }
}
