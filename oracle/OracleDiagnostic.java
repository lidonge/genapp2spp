// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import free.cobol2java.java.AccessStatusSink;
import free.cobol2java.java.CobolGroup;
import free.cobol2java.java.ProgramControlService;
import free.cobol2java.java.ServiceManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import pilot.PilotFixture;

final class OracleDiagnostic {
    private final JsonNode request;
    private final Connection database;
    private final boolean linked;

    OracleDiagnostic(JsonNode request, Connection database, boolean linked) {
        this.request = request;
        this.database = database;
        this.linked = linked;
    }

    static String run(JsonNode request, byte[] image, Connection database, ObjectNode reply) {
        boolean linked = !request.path("invokingProgram").asText("").isBlank();
        var diagnostic = new OracleDiagnostic(request, database, linked);
        OracleVsamLookup.install(Map.of(ProgramControlService.class, new OracleEnvironment()));
        OracleEnvironment.commareaLength = request.required("length").intValue();
        try {
            String acknowledgement = diagnostic.log(PilotFixture.read(image, 0, 90));
            if (!linked) {
                reply.put("lookup", acknowledgement);
            }
        } finally {
            ServiceManager.clearServiceContainer();
        }
        return "";
    }

    void fromLink(Object value) {
        log(PilotFixture.fixed(CobolGroup.stringValue(value), 90));
    }

    private String log(String payload) {
        var program = new Lgstsq();
        program.diagnostic = this;
        var area = new Lgstsq.Dfhcommarea();
        area.commaData = payload;
        try {
            program.procedure(area);
        } catch (OracleEnvironment.ReturnToCaller done) {
            // Normal diagnostic RETURN.
        }
        return program.response();
    }

    String systemId() {
        return PilotFixture.fixed(request.path("systemId").asText(""), 4);
    }

    String invokingProgram() {
        return linked ? "CALLER  " : " ".repeat(8);
    }

    String terminalData() {
        return request.path("diagnosticPayload").asText("");
    }

    void writeTd(String queue, String data, AccessStatusSink status) {
        append("TD:" + queue, data);
        status.publish(0, 0);
    }

    void writeTs(String queue, String data, AccessStatusSink status) {
        if (!request.path("diagnosticQueueAvailable").asBoolean(true)) {
            status.publish(18, 0);
            return;
        }
        if (queue.equals("GENAERRS")) {
            try (var sql = database.prepareStatement(
                    "INSERT INTO GENAERRS SELECT COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? FROM GENAERRS")) {
                sql.setString(1, data);
                sql.executeUpdate();
            } catch (SQLException failure) {
                throw new IllegalStateException("WRITEQ TS GENAERRS", failure);
            }
        } else {
            append("TS:" + queue, data);
        }
        status.publish(0, 0);
    }

    private void append(String key, String text) {
        try (var sql = database.prepareStatement("INSERT INTO CICS_DIAGNOSTICS "
                + "SELECT ?, COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? FROM CICS_DIAGNOSTICS WHERE QUEUE_KEY = ?")) {
            sql.setString(1, key);
            sql.setString(2, text);
            sql.setString(3, key);
            sql.executeUpdate();
        } catch (SQLException failure) {
            throw new IllegalStateException("CICS diagnostic output", failure);
        }
    }
}
