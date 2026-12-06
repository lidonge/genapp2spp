// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import free.cobol2java.cics.CicsDataAccessException;
import free.cobol2java.cics.DuplicateKeyException;
import free.cobol2java.java.AccessStatusSink;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;

final class KsdspolyRepository {
    private final Connection database;

    KsdspolyRepository(Connection database) {
        this.database = database;
    }

    void write(String key, byte[] data) {
        try (var sql = database.prepareStatement("INSERT INTO KSDSPOLY VALUES (?, ?)")) {
            sql.setString(1, key);
            sql.setBytes(2, record(key, data));
            sql.executeUpdate();
        } catch (SQLException failure) {
            if ("23505".equals(failure.getSQLState())) {
                throw new DuplicateKeyException(key);
            }
            throw new CicsDataAccessException("KSDSPOLY WRITE", failure);
        }
    }

    void delete(String key) {
        try (var sql = database.prepareStatement("DELETE FROM KSDSPOLY WHERE RECORD_KEY = ?")) {
            sql.setString(1, key);
            if (sql.executeUpdate() == 0) {
                throw new CicsDataAccessException("Missing KSDSPOLY key " + key);
            }
        } catch (SQLException failure) {
            throw new CicsDataAccessException("KSDSPOLY DELETE", failure);
        }
    }

    Object readRecord(String file, String key, boolean update, AccessStatusSink status) {
        try (var sql = database.prepareStatement("SELECT RECORD_BYTES FROM KSDSPOLY WHERE RECORD_KEY = ? FOR UPDATE")) {
            sql.setString(1, key);
            try (var rows = sql.executeQuery()) {
                if (rows.next()) {
                    status.publish(0, 0);
                    return new String(rows.getBytes(1), StandardCharsets.ISO_8859_1);
                }
                status.publish(13, 1);
                return null;
            }
        } catch (SQLException failure) {
            status.publish(16, 9);
            return null;
        }
    }

    Object readAtOrAbove(String key, AccessStatusSink status) {
        try (var sql = database.prepareStatement(
                "SELECT RECORD_BYTES FROM KSDSPOLY WHERE RECORD_KEY >= ? ORDER BY RECORD_KEY FETCH FIRST ROW ONLY")) {
            sql.setString(1, key);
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

    void rewriteRecord(String key, byte[] data, AccessStatusSink status) {
        try (var sql = database.prepareStatement("UPDATE KSDSPOLY SET RECORD_BYTES = ? WHERE RECORD_KEY = ?")) {
            sql.setBytes(1, record(key, data));
            sql.setString(2, key);
            int affected = sql.executeUpdate();
            status.publish(affected == 1 ? 0 : 13, affected == 1 ? 0 : 1);
        } catch (SQLException failure) {
            status.publish(16, 9);
        }
    }

    private static byte[] record(String key, byte[] data) {
        byte[] image = new byte[64];
        System.arraycopy(key.getBytes(StandardCharsets.US_ASCII), 0, image, 0, 21);
        System.arraycopy(data, 0, image, 21, 43);
        return image;
    }
}
