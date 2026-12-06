// Based on IBM CICS GENAPP SSMAP and LGCMAREA. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.function.BiFunction;

public final class PolicyMenuArea {
    public static final PolicyMenuArea MOTOR = new PolicyMenuArea(List.of(
        new Field("policyNumber", 3, 10, 18, 10, true),
        new Field("customerNumber", 16, 10, 8, 10, true),
        new Field("issueDate", 29, 10, 28, 10, false),
        new Field("expiryDate", 42, 10, 38, 10, false),
        new Field("make", 55, 20, 100, 15, false),
        new Field("model", 78, 20, 115, 15, false),
        new Field("value", 101, 6, 130, 6, true),
        new Field("registration", 110, 7, 136, 7, false),
        new Field("colour", 120, 8, 143, 8, false),
        new Field("engineCapacity", 131, 8, 151, 4, true),
        new Field("manufactured", 142, 10, 155, 10, false),
        new Field("accidents", 155, 6, 171, 6, true),
        new Field("premium", 164, 6, 165, 6, true),
        new Field("option", 173, 1, 0, 0, false),
        new Field("message", 177, 40, 0, 0, false)
    ), 11);

    public static final PolicyMenuArea HOUSE = new PolicyMenuArea(List.of(
        new Field("policyNumber", 3, 10, 18, 10, true),
        new Field("customerNumber", 16, 10, 8, 10, true),
        new Field("issueDate", 29, 10, 28, 10, false),
        new Field("expiryDate", 42, 10, 38, 10, false),
        new Field("propertyType", 55, 15, 100, 15, false),
        new Field("bedrooms", 73, 3, 115, 3, true),
        new Field("value", 79, 8, 118, 8, true),
        new Field("houseName", 90, 20, 126, 20, false),
        new Field("houseNumber", 113, 4, 146, 4, false),
        new Field("postcode", 120, 8, 150, 8, false),
        new Field("option", 131, 1, 0, 0, false),
        new Field("message", 135, 40, 0, 0, false)
    ), 10);

    public static final PolicyMenuArea ENDOWMENT = new PolicyMenuArea(List.of(
        new Field("policyNumber", 3, 10, 18, 10, true),
        new Field("customerNumber", 16, 10, 8, 10, true),
        new Field("issueDate", 29, 10, 28, 10, false),
        new Field("expiryDate", 42, 10, 38, 10, false),
        new Field("fundName", 55, 10, 103, 10, false),
        new Field("term", 68, 2, 113, 2, true),
        new Field("sumAssured", 73, 6, 115, 6, true),
        new Field("lifeAssured", 82, 25, 121, 31, false),
        new Field("withProfits", 110, 1, 100, 1, false),
        new Field("equities", 114, 1, 101, 1, false),
        new Field("managedFund", 118, 1, 102, 1, false),
        new Field("option", 122, 1, 0, 0, false),
        new Field("message", 126, 40, 0, 0, false)
    ), 11);

    public static final PolicyMenuArea COMMERCIAL = new PolicyMenuArea(List.of(
        new Field("policyNumber", 3, 10, 18, 10, true),
        new Field("customerNumber", 16, 10, 8, 10, true),
        new Field("issueDate", 29, 10, 28, 10, false),
        new Field("expiryDate", 42, 10, 38, 10, false),
        new Field("address", 55, 25, 100, 255, false),
        new Field("postcode", 83, 8, 355, 8, false),
        new Field("latitude", 94, 11, 363, 11, false),
        new Field("longitude", 108, 11, 374, 11, false),
        new Field("insuredCustomer", 122, 25, 385, 255, false),
        new Field("propertyType", 150, 25, 640, 255, false),
        new Field("firePeril", 178, 4, 895, 4, true),
        new Field("firePremium", 185, 8, 899, 8, true),
        new Field("crimePeril", 196, 4, 907, 4, true),
        new Field("crimePremium", 203, 8, 911, 8, true),
        new Field("floodPeril", 214, 4, 919, 4, true),
        new Field("floodPremium", 221, 8, 923, 8, true),
        new Field("weatherPeril", 232, 4, 931, 4, true),
        new Field("weatherPremium", 239, 8, 935, 8, true),
        new Field("status", 250, 4, 943, 4, true),
        new Field("rejectionReason", 257, 25, 947, 255, false),
        new Field("option", 285, 1, 0, 0, false),
        new Field("message", 289, 40, 0, 0, false)
    ), 20);

    public record Field(String name, int mapOffset, int mapWidth, int areaOffset, int areaWidth,
                        boolean displayNumber) {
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
            String value = PilotFixture.read(image, areaOffset, areaWidth);
            if (displayNumber && value.isBlank()) {
                value = PilotFixture.digits(0, areaWidth);
            }
            response.put(name, PilotFixture.fixed(value, mapWidth));
        }
    }

    private final List<Field> fields;
    private final int clearUntil;

    private PolicyMenuArea(List<Field> fields, int clearUntil) {
        this.fields = fields;
        this.clearUntil = clearUntil;
    }

    public List<Field> fields() {
        return fields;
    }

    public ObjectNode request(JsonNode input) {
        var result = PilotFixture.JSON.createObjectNode();
        for (Field field : fields) {
            String defaultValue = field.displayNumber ? "0" : "";
            result.put(field.name, PilotFixture.fixed(input.path(field.name).asText(defaultValue), field.mapWidth));
        }
        return result.put("message", "");
    }

    public ObjectNode response(BiFunction<Integer, Integer, String> read) {
        var result = PilotFixture.JSON.createObjectNode();
        for (Field field : fields) {
            String value = read.apply(field.mapOffset, field.mapWidth);
            result.put(field.name, field.name.equals("message") ? value.stripTrailing() : value);
        }
        return result;
    }

    public void select(byte[] image, ObjectNode request) {
        fields.get(1).toArea(image, request);
        fields.get(0).toArea(image, request);
    }

    public void selectCommercial(byte[] image, ObjectNode request, String inquiry) {
        if (inquiry.equals("BothKeys") || inquiry.equals("CustomerKey")) {
            fields.get(1).toArea(image, request);
        }
        if (inquiry.equals("BothKeys") || inquiry.equals("PolicyKey")) {
            fields.get(0).toArea(image, request);
        }
        if (inquiry.equals("Postcode")) {
            fields.get(5).toArea(image, request);
        }
    }

    public void prepareWrite(byte[] image, ObjectNode request) {
        fields.get(1).toArea(image, request);
        if (this != COMMERCIAL) {
            PilotFixture.put(image, 74, 10, "0000000000");
            PilotFixture.put(image, 84, 10, "");
            PilotFixture.put(image, 94, 6, "000000");
        }
        for (Field field : fields.subList(2, fields.size() - 2)) {
            field.toArea(image, request);
        }
    }

    public void project(byte[] image, ObjectNode response) {
        if (this == COMMERCIAL) {
            fields.get(0).fromArea(image, response);
            fields.get(1).fromArea(image, response);
        }
        for (Field field : fields.subList(2, fields.size() - 2)) {
            field.fromArea(image, response);
        }
    }

    public void setAssignedKeys(byte[] image, ObjectNode response, boolean added) {
        fields.get(1).fromArea(image, response);
        fields.get(0).fromArea(image, response);
        if (added && this == ENDOWMENT) {
            fields.get(4).fromArea(image, response);
        }
        response.put("option", " ");
    }

    public void clearDeletedFacts(ObjectNode response) {
        int first = this == COMMERCIAL ? 3 : 2;
        for (Field field : fields.subList(first, clearUntil)) {
            response.put(field.name, " ".repeat(field.mapWidth));
        }
    }
}
