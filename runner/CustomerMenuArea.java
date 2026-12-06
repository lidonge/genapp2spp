// Based on IBM CICS GENAPP SSMAP and LGCMAREA. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BiFunction;

/** Plain fields used by the headless customer request and response adapters. */
public final class CustomerMenuArea {
    public enum Contact {
        FirstName("firstName", 16, 18, 10),
        LastName("lastName", 29, 28, 20),
        BirthDate("birthDate", 52, 48, 10),
        HouseName("houseName", 65, 58, 20),
        HouseNumber("houseNumber", 88, 78, 4),
        Postcode("postcode", 95, 82, 8),
        HomePhone("homePhone", 106, 113, 20),
        MobilePhone("mobilePhone", 129, 93, 20),
        Email("email", 152, 133, 27);

        public final String field;
        public final int mapOffset;
        public final int areaOffset;
        public final int width;

        Contact(String field, int mapOffset, int areaOffset, int width) {
            this.field = field;
            this.mapOffset = mapOffset;
            this.areaOffset = areaOffset;
            this.width = width;
        }
    }

    private CustomerMenuArea() {}

    public static String fixed(String value, int width) {
        return (value + " ".repeat(width)).substring(0, width);
    }

    public static ObjectNode requestFields(JsonNode input) {
        var fields = PilotFixture.JSON.createObjectNode()
            .put("customerNumber", PilotFixture.digits(input.path("customerNumber").asLong(), 10))
            .put("option", fixed(input.path("option").asText(""), 1))
            .put("message", "");
        for (Contact contact : Contact.values()) {
            fields.put(contact.field, fixed(input.path(contact.field).asText(""), contact.width));
        }
        return fields;
    }

    public static ObjectNode mapFields(BiFunction<Integer, Integer, String> read) {
        var fields = PilotFixture.JSON.createObjectNode()
            .put("customerNumber", read.apply(3, 10))
            .put("option", read.apply(182, 1))
            .put("message", read.apply(186, 40).stripTrailing());
        for (Contact contact : Contact.values()) {
            fields.put(contact.field, read.apply(contact.mapOffset, contact.width));
        }
        return fields;
    }

    public static void initialize(byte[] area) {
        Arrays.fill(area, (byte) ' ');
        Arrays.fill(area, 6, 18, (byte) '0');
    }

    public static void prepareWrite(byte[] area, JsonNode fields) {
        for (Contact contact : Contact.values()) {
            int width = contact == Contact.Email ? 100 : contact.width;
            PilotFixture.put(area, contact.areaOffset, width, fields.required(contact.field).asText());
        }
        for (int offset = 0; offset < area.length; offset++) {
            if (area[offset] == 0) {
                area[offset] = ' ';
            }
        }
        Contact postcode = Contact.Postcode;
        String normalized = PilotFixture.read(area, postcode.areaOffset, postcode.width).toUpperCase(Locale.ROOT);
        PilotFixture.put(area, postcode.areaOffset, postcode.width, normalized);
    }
}
