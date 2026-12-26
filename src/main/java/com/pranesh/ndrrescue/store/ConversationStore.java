package com.pranesh.ndrrescue.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.pranesh.ndrrescue.util.Hash;

/**
 * Keeps conversations in memory. A pilot trade-off: a restart loses chat history, but never
 * causes a double write, because idempotency keys are derived from the data, not stored here.
 */
public class ConversationStore {

    private final Map<String, Conversation> byId = new ConcurrentHashMap<String, Conversation>();
    /** Hashes of opted-out phone numbers, so we never message them again on a new NDR. */
    private final Set<String> optedOut = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    /** Idempotency keys of writes the TMS accepted. */
    private final Set<String> writtenKeys = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    public void save(Conversation conversation) {
        byId.put(conversation.id, conversation);
    }

    public Conversation get(String id) {
        return byId.get(id);
    }

    public List<Conversation> all() {
        List<Conversation> list = new ArrayList<Conversation>(byId.values());
        Collections.sort(list, new Comparator<Conversation>() {
            @Override
            public int compare(Conversation a, Conversation b) {
                return Long.compare(b.createdAt, a.createdAt);
            }
        });
        return list;
    }

    public boolean hasActiveFor(String awb) {
        for (Conversation c : byId.values()) {
            if (awb.equals(c.awb) && c.status != Conversation.Status.CLOSED) {
                return true;
            }
        }
        return false;
    }

    public void addOptOut(String phone) {
        if (phone != null) {
            optedOut.add(Hash.sha256(phone));
        }
    }

    public boolean isOptedOut(String phone) {
        return phone != null && optedOut.contains(Hash.sha256(phone));
    }

    public boolean wasWritten(String idempotencyKey) {
        return writtenKeys.contains(idempotencyKey);
    }

    public void markWritten(String idempotencyKey) {
        writtenKeys.add(idempotencyKey);
    }
}
