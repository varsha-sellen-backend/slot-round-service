package com.slotsim.engine;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.Yaml;

/** Loads the paytable from YAML. Plain Java so the RTP simulator can use it without Spring. */
public final class PaytableLoader {

    private PaytableLoader() {
    }

    @SuppressWarnings("unchecked")
    public static Paytable fromClasspath(String resource) {
        try (InputStream in = PaytableLoader.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalArgumentException("Paytable not found: " + resource);
            }
            Map<String, Object> raw = new Yaml().load(in);
            return new Paytable(
                    String.valueOf(raw.get("version")),
                    (Integer) raw.get("rows"),
                    (List<List<String>>) raw.get("reels"),
                    (List<List<Integer>>) raw.get("paylines"),
                    (Map<String, List<Integer>>) raw.get("pays"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
