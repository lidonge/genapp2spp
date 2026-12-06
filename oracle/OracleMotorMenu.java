// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import free.cobol2java.java.CellValue;
import pilot.MotorMenuArea;

final class OracleMotorMenu {
    private final JsonNode request;
    private final ArrayNode replies;
    private int receives;

    OracleMotorMenu(JsonNode request, ArrayNode replies) {
        this.request = request;
        this.replies = replies;
    }

    void receive(CellValue map) {
        var values = MotorMenuArea.request(request.required(receives++ == 0 ? "menu" : "edit"));
        for (var field : MotorMenuArea.Field.values()) {
            map.characters(field.mapOffset, field.mapWidth, values.required(field.name).asText(), false);
        }
    }

    void send(CellValue map) {
        replies.add(MotorMenuArea.response(map::state));
    }
}
