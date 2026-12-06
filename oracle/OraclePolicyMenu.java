// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import free.cobol2java.java.CellValue;
import pilot.PolicyMenuArea;

final class OraclePolicyMenu {
    private final JsonNode request;
    private final ArrayNode replies;
    private final PolicyMenuArea layout;
    private int receives;

    OraclePolicyMenu(JsonNode request, ArrayNode replies, PolicyMenuArea layout) {
        this.request = request;
        this.replies = replies;
        this.layout = layout;
    }

    void receive(CellValue map) {
        var values = layout.request(request.required(receives++ == 0 ? "menu" : "edit"));
        for (var field : layout.fields()) {
            map.characters(field.mapOffset(), field.mapWidth(), values.required(field.name()).asText(), false);
        }
    }

    void send(CellValue map) {
        replies.add(layout.response(map::state));
    }
}
