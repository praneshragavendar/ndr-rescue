package com.pranesh.ndrrescue.store;

import java.util.ArrayList;
import java.util.List;

/** Address parts collected so far, possibly over several messages. */
public class AddressDraft {

    public String line1;
    public String landmark;
    public String pincode;
    /** City from the TMS pincode check, when it tells us one. */
    public String city;
    public boolean awaitingPincode;
    public boolean awaitingLandmark;
    /** Pincodes we refused. They must never be written to the TMS. */
    public final List<String> rejectedPincodes = new ArrayList<String>();

    public boolean isStarted() {
        return line1 != null || landmark != null || pincode != null || awaitingPincode;
    }
}
