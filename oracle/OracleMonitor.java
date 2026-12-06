// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import free.cobol2java.java.AccessStatusSink;
import free.cobol2java.java.ProgramControlService;
import free.cobol2java.java.QueueAccessService;
import free.cobol2java.java.ServiceManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Map;
import pilot.PilotFixture;

final class OracleMonitor implements QueueAccessService {
    private final Connection database;

    private OracleMonitor(Connection database) {
        this.database = database;
    }

    static String run(Connection database) {
        var monitor = new OracleMonitor(database);
        OracleVsamLookup.install(Map.of(QueueAccessService.class, monitor, ProgramControlService.class, new OracleEnvironment()));
        try {
            var program = new Lgwebst5();
            program.monitor = monitor;
            program.procedure(new Lgwebst5.Dfhcommarea());
        } catch (OracleEnvironment.ReturnToCaller done) {
            // End of the locally observed refresh.
        } finally {
            ServiceManager.clearServiceContainer();
        }
        return "";
    }

    Integer counter(String name) {
        try (var sql = database.prepareStatement("SELECT TALLY FROM GENACOUNT WHERE COUNTER_KEY = ?")) {
            sql.setString(1, PilotFixture.fixed(name, 16));
            try (var rows = sql.executeQuery()) {
                return rows.next() ? rows.getInt(1) : null;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("QUERY COUNTER", failure);
        }
    }

    LocalDateTime clock() {
        return LocalDateTime.parse(OracleEnvironment.clock.replace(' ', 'T'));
    }

    int scheduleRefresh() {
        try (var sql = database.prepareStatement("INSERT INTO GENAREFRESH VALUES ('SSST', 60)")) {
            sql.executeUpdate();
            return 0;
        } catch (SQLException failure) {
            throw new IllegalStateException("START SSST", failure);
        }
    }

    @Override
    public Object readTs(Object queue, Object item, Object length, AccessStatusSink status) {
        try (var sql = database.prepareStatement(
                "SELECT RECORD_TEXT FROM GENAMETRIC WHERE QUEUE_KEY = ? AND ITEM_NUMBER = ?")) {
            sql.setString(1, queue.toString());
            sql.setInt(2, ((Number) item).intValue());
            try (var rows = sql.executeQuery()) {
                if (rows.next()) {
                    status.publish(0, 0);
                    return PilotFixture.fixed(rows.getString(1), ((Number) length).intValue());
                }
            }
            status.publish(44, 0);
            return null;
        } catch (SQLException failure) {
            throw new IllegalStateException("Monitor READQ TS", failure);
        }
    }

    @Override
    public void deleteTs(Object queue, AccessStatusSink status) {
        try (var sql = database.prepareStatement("DELETE FROM GENAMETRIC WHERE QUEUE_KEY = ?")) {
            sql.setString(1, queue.toString());
            status.publish(sql.executeUpdate() > 0 ? 0 : 44, 0);
        } catch (SQLException failure) {
            throw new IllegalStateException("Monitor DELETEQ TS", failure);
        }
    }

    @Override
    public void writeTs(Object queue, Object data, Object length, Object item, AccessStatusSink status) {
        try (var sql = database.prepareStatement("INSERT INTO GENAMETRIC "
                + "SELECT ?, COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? FROM GENAMETRIC WHERE QUEUE_KEY = ?")) {
            sql.setString(1, queue.toString());
            sql.setString(2, PilotFixture.fixed(data.toString(), ((Number) length).intValue()));
            sql.setString(3, queue.toString());
            sql.executeUpdate();
            status.publish(0, 0);
        } catch (SQLException failure) {
            throw new IllegalStateException("Monitor WRITEQ TS", failure);
        }
    }

    @Override
    public boolean dispatchControlFlow(AccessStatusSink status) { return false; }

    @Override
    public void writeTd(Object queue, Object record, Object length, AccessStatusSink status) {
        throw new UnsupportedOperationException("WRITEQ TD");
    }
}
