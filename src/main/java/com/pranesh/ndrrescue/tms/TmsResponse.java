package com.pranesh.ndrrescue.tms;

import com.fasterxml.jackson.databind.JsonNode;

public class TmsResponse {

    public final int status;
    public final JsonNode body;
    public final String raw;

    public TmsResponse(int status, JsonNode body, String raw) {
        this.status = status;
        this.body = body;
        this.raw = raw;
    }

    public boolean isSuccess() {
        return status >= 200 && status < 300;
    }
}
