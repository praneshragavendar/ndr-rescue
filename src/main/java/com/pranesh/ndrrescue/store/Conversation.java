package com.pranesh.ndrrescue.store;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.pranesh.ndrrescue.util.Masker;

/** One chat with one customer about one failed delivery (one NDR). */
public class Conversation {

    public enum Status {
        WAITING_CUSTOMER,
        AWAITING_CONFIRMATION,
        RESOLVED,
        HANDED_TO_OPS,
        CLOSED,
        OPTED_OUT
    }

    public String id;
    public String awb;
    public String ndrId;
    public String brand;
    public String reasonCode;
    public String courierRemark;
    public String city;
    public String source;
    public int codAmount;
    public String customerFirstName;

    @JsonIgnore
    public String customerName;
    @JsonIgnore
    public String customerPhone;
    /** The TMS key this conversation must use. A secret: never returned or logged. */
    @JsonIgnore
    public String tmsKey;

    public String language = "en";
    public Status status = Status.WAITING_CUSTOMER;
    public Proposal pending;
    public final AddressDraft address = new AddressDraft();
    public Integer draftDayOffset;
    public String draftSlot;

    /** Final result: reattempt, address_update, prepaid, rto, opt_out, close_politely, no_reply. */
    public String outcome;
    public boolean humanTakeover;
    public boolean reminderSent;

    public long createdAt;
    public long lastAgentAt;
    public long lastCustomerAt;
    public long reminderAt;
    public long resolvedAt;

    public int llmCalls;
    public long llmTokens;

    public final List<Message> messages = new ArrayList<Message>();
    public final List<Event> events = new ArrayList<Event>();

    public String getMaskedPhone() {
        return customerPhone == null ? null : Masker.maskPhone(customerPhone);
    }

    public void addMessage(String role, String text, long at) {
        messages.add(new Message(role, text, at));
    }

    public void addEvent(String type, String detail, long at) {
        events.add(new Event(at, type, detail));
    }

    public boolean isWaitingForCustomer() {
        return status == Status.WAITING_CUSTOMER || status == Status.AWAITING_CONFIRMATION;
    }

    /** Last reply kind we sent (for example OPENING, CONFIRM_REATTEMPT). Used by the eval. */
    @JsonIgnore
    public String lastReplyKind() {
        for (int i = events.size() - 1; i >= 0; i--) {
            if ("agent_reply".equals(events.get(i).type)) {
                return events.get(i).detail;
            }
        }
        return null;
    }
}
