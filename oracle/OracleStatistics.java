// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import free.cobol2java.java.AccessStatusSink;
import free.cobol2java.java.QueueAccessService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import pilot.PilotFixture;

final class OracleStatistics implements QueueAccessService {
    private final JsonNode input;
    private final Connection database;

    OracleStatistics(JsonNode input, Connection database) {
        this.input = input;
        this.database = database;
    }

    String container(String field, int width) {
        return PilotFixture.fixed(input.path(field).asText(""), width);
    }

    int status(String field) {
        return input.hasNonNull(field) ? 0 : 122;
    }

    LocalDateTime clock() {
        return LocalDateTime.parse(OracleEnvironment.clock.replace(' ', 'T'));
    }

    int increment(String request, String result) {
        if (!input.path("counterAvailable").asBoolean(true)) {
            return 16;
        }
        String key = "GENA" + request + result + "    ";
        try (var statement = database.prepareStatement(
                "UPDATE GENACOUNT SET TALLY = TALLY + 1 WHERE COUNTER_KEY = ?")) {
            statement.setString(1, key);
            return statement.executeUpdate() == 1 ? 0 : 16;
        } catch (SQLException failure) {
            throw new IllegalStateException("GENA GET COUNTER", failure);
        }
    }

    @Override
    public Object readTs(Object queue, Object item, Object length, AccessStatusSink status) {
        if (input.path("startReadError").asBoolean()) {
            status.publish(16, 0);
            return null;
        }
        try (var statement = database.createStatement();
             var records = statement.executeQuery("SELECT RECORD_TEXT FROM GENASTRT WHERE ITEM_NUMBER = 1")) {
            if (records.next()) {
                status.publish(0, 0);
                return records.getString(1);
            }
            status.publish(44, 0);
            return null;
        } catch (SQLException failure) {
            throw new IllegalStateException("GENASTRT READQ", failure);
        }
    }

    @Override
    public void writeTs(Object queue, Object record, Object length, Object item, AccessStatusSink status) {
        try (var statement = database.prepareStatement("INSERT INTO GENASTRT VALUES (1, ?)")) {
            statement.setString(1, (String) record);
            statement.executeUpdate();
            status.publish(0, 0);
        } catch (SQLException failure) {
            throw new IllegalStateException("GENASTRT WRITEQ", failure);
        }
    }

    @Override
    public boolean dispatchControlFlow(AccessStatusSink status) {
        return false;
    }

    @Override
    public void deleteTs(Object queue, AccessStatusSink status) {
        throw new UnsupportedOperationException("DELETEQ TS");
    }

    @Override
    public void writeTd(Object queue, Object record, Object length, AccessStatusSink status) {
        throw new UnsupportedOperationException("WRITEQ TD");
    }
}
