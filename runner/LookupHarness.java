// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot;

import com.fasterxml.jackson.databind.JsonNode;

public final class LookupHarness {
    private LookupHarness() {}

    public static boolean linked(JsonNode input) {
        return input.path("startCode").asText("").startsWith("D")
            || !input.path("invokingProgram").asText("").isBlank();
    }

    public static int fraction(JsonNode input) {
        int fraction = input.path("sampleFraction").asInt(5000);
        if (fraction < 0 || fraction >= 10000) {
            throw new IllegalArgumentException("sampleFraction outside [0, 10000)");
        }
        return fraction;
    }
}
