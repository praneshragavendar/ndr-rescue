package com.pranesh.ndrrescue.agent;

/** Understands a message the rules could not place. Gets masked text only. */
public interface LlmClassifier {

    class Result {
        /** reattempt, address, prepaid, rto, stop, abuse, discount, yes, no, off_topic, unclear */
        public String intent = "unclear";
        public Integer dayOffset;
        public String slot;
        public long tokens;
    }

    /** Returns null if the model could not be reached; the caller then falls back to rules. */
    Result classify(String maskedText, String reasonCode, String state);
}
