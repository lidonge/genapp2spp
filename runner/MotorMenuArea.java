// Based on IBM CICS GENAPP SSMAP and LGCMAREA. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.function.BiFunction;

public final class MotorMenuArea {
    public enum Field {
        Policy("policyNumber", 3, 10, 18, 10, true),
        Customer("customerNumber", 16, 10, 8, 10, true),
        Issue("issueDate", 29, 10, 28, 10, false),
        Expiry("expiryDate", 42, 10, 38, 10, false),
        Make("make", 55, 20, 100, 15, false),
        Model("model", 78, 20, 115, 15, false),
        Value("value", 101, 6, 130, 6, true),
        Registration("registration", 110, 7, 136, 7, false),
        Colour("colour", 120, 8, 143, 8, false),
        Engine("engineCapacity", 131, 8, 151, 4, true),
        Manufactured("manufactured", 142, 10, 155, 10, false),
        Accidents("accidents", 155, 6, 171, 6, true),
        Premium("premium", 164, 6, 165, 6, true),
        Option("option", 173, 1, 0, 0, false),
        Message("message", 177, 40, 0, 0, false);

        public final String name;
        public final int mapOffset;
        public final int mapWidth;
        final int areaOffset;
        final int areaWidth;
        final boolean displayNumber;

        Field(String name, int mapOffset, int mapWidth, int areaOffset, int areaWidth, boolean displayNumber) {
            this.name = name;
            this.mapOffset = mapOffset;
            this.mapWidth = mapWidth;
            this.areaOffset = areaOffset;
            this.areaWidth = areaWidth;
            this.displayNumber = displayNumber;
        }

        void toArea(byte[] image, ObjectNode request) {
            String text = request.required(name).asText();
            if (displayNumber) {
                long value = Long.parseLong(text.strip());
                String digits = PilotFixture.digits(value, areaWidth);
                text = digits.substring(digits.length() - areaWidth);
            }
            PilotFixture.put(image, areaOffset, areaWidth, text);
        }

        void fromArea(byte[] image, ObjectNode response) {
            response.put(name, PilotFixture.fixed(PilotFixture.read(image, areaOffset, areaWidth), mapWidth));
        }
    }

    private MotorMenuArea() {}

    public static ObjectNode request(JsonNode input) {
        var fields = PilotFixture.JSON.createObjectNode();
        for (Field field : Field.values()) {
            String defaultValue = field.displayNumber ? "0" : "";
            fields.put(field.name, PilotFixture.fixed(input.path(field.name).asText(defaultValue), field.mapWidth));
        }
        return fields.put("message", "");
    }

    public static ObjectNode response(BiFunction<Integer, Integer, String> read) {
        var fields = PilotFixture.JSON.createObjectNode();
        for (Field field : Field.values()) {
            String value = read.apply(field.mapOffset, field.mapWidth);
            fields.put(field.name, field == Field.Message ? value.stripTrailing() : value);
        }
        return fields;
    }

    public static void select(byte[] image, ObjectNode request) {
        Field.Customer.toArea(image, request);
        Field.Policy.toArea(image, request);
    }

    public static void prepareWrite(byte[] image, ObjectNode request) {
        Field.Customer.toArea(image, request);
        PilotFixture.put(image, 74, 10, "0000000000");
        PilotFixture.put(image, 84, 10, "");
        PilotFixture.put(image, 94, 6, "000000");
        for (Field field : Field.values()) {
            if (field.ordinal() >= Field.Issue.ordinal() && field.ordinal() <= Field.Premium.ordinal()) {
                field.toArea(image, request);
            }
        }
    }

    public static void project(byte[] image, ObjectNode response) {
        for (Field field : Field.values()) {
            if (field.ordinal() >= Field.Issue.ordinal() && field.ordinal() <= Field.Premium.ordinal()) {
                field.fromArea(image, response);
            }
        }
    }

    public static void setAssignedKeys(byte[] image, ObjectNode response) {
        Field.Customer.fromArea(image, response);
        Field.Policy.fromArea(image, response);
        response.put("option", " ");
    }

    public static void clearDeletedFacts(ObjectNode response) {
        for (Field field : Field.values()) {
            if (field.ordinal() >= Field.Issue.ordinal() && field.ordinal() <= Field.Manufactured.ordinal()) {
                response.put(field.name, " ".repeat(field.mapWidth));
            }
        }
    }
}
