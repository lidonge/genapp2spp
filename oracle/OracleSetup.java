// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import free.cobol2java.java.AccessStatusSink;
import free.cobol2java.java.QueueAccessService;
import free.cobol2java.java.ProgramControlService;
import free.cobol2java.java.ServiceManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import pilot.PilotFixture;

final class OracleSetup implements QueueAccessService {
    private final JsonNode request;
    private final Connection database;

    OracleSetup(JsonNode request, Connection database) {
        this.request = request;
        this.database = database;
    }

    static String run(JsonNode request, Connection database, ObjectNode reply) {
        var setup = new OracleSetup(request, database);
        OracleVsamLookup.install(Map.of(QueueAccessService.class, setup, ProgramControlService.class, new OracleEnvironment()));
        var program = new Lgsetup();
        program.setup = setup;
        try {
            program.procedure(new Lgsetup.Dfhcommarea(), null, null);
        } catch (OracleEnvironment.ReturnToCaller done) {
            // End of the setup transaction.
        } finally {
            ServiceManager.clearServiceContainer();
        }
        reply.put("lookup", program.response());
        return "";
    }

    String lastCustomer() {
        return request.path("lastCustomer").asText("");
    }

    int deleteCounter(String name) {
        if (!request.path("counterAvailable").asBoolean(true)) {
            return 16;
        }
        try (var statement = database.prepareStatement("DELETE FROM GENACOUNT WHERE COUNTER_KEY = ?")) {
            statement.setString(1, name);
            return statement.executeUpdate() == 1 ? 0 : 16;
        } catch (SQLException failure) {
            throw new IllegalStateException("DELETE COUNTER", failure);
        }
    }

    int defineCounter(String name, int value) {
        if (!request.path("counterAvailable").asBoolean(true)) {
            return 16;
        }
        try (var statement = database.prepareStatement("INSERT INTO GENACOUNT VALUES (?, ?)")) {
            statement.setString(1, name);
            statement.setInt(2, value);
            statement.executeUpdate();
            return 0;
        } catch (SQLException failure) {
            throw new IllegalStateException("DEFINE COUNTER", failure);
        }
    }

    @Override
    public void deleteTs(Object queue, AccessStatusSink status) {
        String table = queue.toString().stripTrailing();
        if (!Set.of("GENAERRS", "GENASTRT", "GENASTAT", "GENACNTL").contains(table)) {
            throw new IllegalArgumentException("Unexpected GENAPP queue " + table);
        }
        try (var statement = database.createStatement()) {
            status.publish(statement.executeUpdate("DELETE FROM " + table) > 0 ? 0 : 44, 0);
        } catch (SQLException failure) {
            throw new IllegalStateException("DELETEQ TS", failure);
        }
    }

    @Override
    public void writeTs(Object queue, Object record, Object length, Object item, AccessStatusSink status) {
        try (var statement = database.prepareStatement(
                "INSERT INTO GENACNTL SELECT COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? FROM GENACNTL")) {
            statement.setString(1, PilotFixture.fixed(record.toString(), ((Number) length).intValue()));
            statement.executeUpdate();
            status.publish(0, 0);
        } catch (SQLException failure) {
            throw new IllegalStateException("WRITEQ TS", failure);
        }
    }

    @Override
    public boolean dispatchControlFlow(AccessStatusSink status) { return false; }

    @Override
    public Object readTs(Object queue, Object item, Object length, AccessStatusSink status) {
        throw new UnsupportedOperationException("READQ TS");
    }

    @Override
    public void writeTd(Object queue, Object record, Object length, AccessStatusSink status) {
        throw new UnsupportedOperationException("WRITEQ TD");
    }
}
