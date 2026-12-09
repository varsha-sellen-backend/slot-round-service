package com.slotsim.rg;

import java.util.Map;

public record RgDecision(boolean allowed, RgReason reason, String detail, Map<String, Object> facts) {

    public static RgDecision allow() {
        return new RgDecision(true, null, null, Map.of());
    }

    public static RgDecision refuse(RgReason reason, String detail, Map<String, Object> facts) {
        return new RgDecision(false, reason, detail, facts);
    }
}
