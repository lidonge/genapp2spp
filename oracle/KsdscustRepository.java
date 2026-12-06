// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import free.cobol2java.cics.CicsDataAccessException;
import free.cobol2java.cics.DuplicateKeyException;
import free.cobol2java.java.AccessStatusSink;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import pilot.PilotFixture;
import pilot.oracle.models.Lgcmarea;

final class KsdscustRepository {
    private final Connection database;

    KsdscustRepository(Connection database) {
        this.database = database;
    }

    void write(long number, Lgcmarea area) {
        String key = PilotFixture.digits(number, 10);
        try (var sql = database.prepareStatement("INSERT INTO KSDSCUST VALUES (?, ?)")) {
            sql.setString(1, key);
            sql.setBytes(2, record(key, area));
            sql.executeUpdate();
        } catch (SQLException failure) {
            if ("23505".equals(failure.getSQLState())) {
                throw new DuplicateKeyException(key);
            }
            throw new CicsDataAccessException("KSDSCUST WRITE", failure);
        }
    }

    Object readRecord(String file, long number, boolean update, AccessStatusSink status) {
        try (var sql = database.prepareStatement("SELECT RECORD_BYTES FROM KSDSCUST WHERE RECORD_KEY = ? FOR UPDATE")) {
            sql.setString(1, PilotFixture.digits(number, 10));
            try (var rows = sql.executeQuery()) {
                if (rows.next()) {
                    status.publish(0, 0);
                    return new String(rows.getBytes(1), StandardCharsets.ISO_8859_1);
                }
                status.publish(13, 1);
            }
        } catch (SQLException failure) {
            status.publish(16, 9);
        }
        return null;
    }

    Object readAtOrAbove(long number, AccessStatusSink status) {
        try (var sql = database.prepareStatement(
                "SELECT RECORD_BYTES FROM KSDSCUST WHERE RECORD_KEY >= ? ORDER BY RECORD_KEY FETCH FIRST ROW ONLY")) {
            sql.setString(1, PilotFixture.digits(number, 10));
            try (var rows = sql.executeQuery()) {
                if (rows.next()) {
                    status.publish(0, 0);
                    return new String(rows.getBytes(1), StandardCharsets.ISO_8859_1);
                }
                status.publish(13, 1);
            }
        } catch (SQLException failure) {
            status.publish(16, 9);
        }
        return null;
    }

    void rewriteRecord(Lgcmarea area, AccessStatusSink status) {
        String key = PilotFixture.digits(area.caCustomerNum, 10);
        try (var sql = database.prepareStatement("UPDATE KSDSCUST SET RECORD_BYTES = ? WHERE RECORD_KEY = ?")) {
            sql.setBytes(1, record(key, area));
            sql.setString(2, key);
            int affected = sql.executeUpdate();
            status.publish(affected == 1 ? 0 : 13, affected == 1 ? 0 : 1);
        } catch (SQLException failure) {
            status.publish(16, 9);
        }
    }

    private static byte[] record(String key, Lgcmarea area) {
        byte[] bytes = new byte[225];
        System.arraycopy(key.getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 10);
        System.arraycopy(area.caRequestSpecific.$cobolBytes(), 0, bytes, 10, 215);
        return bytes;
    }
}
