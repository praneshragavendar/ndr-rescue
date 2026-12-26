package com.pranesh.ndrrescue.store;

public class Message {

    /** customer, agent (the bot) or ops (a human from the desk). */
    public String role;
    public String text;
    public long at;

    public Message() {
    }

    public Message(String role, String text, long at) {
        this.role = role;
        this.text = text;
        this.at = at;
    }
}
