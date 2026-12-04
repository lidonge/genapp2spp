// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import free.cobol2java.cics.CicsDataAccessException;
import free.cobol2java.cics.DuplicateKeyException;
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
        byte[] bytes = new byte[225];
        System.arraycopy(key.getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 10);
        System.arraycopy(area.caRequestSpecific.$cobolBytes(), 0, bytes, 10, 215);
        try (var sql = database.prepareStatement("INSERT INTO KSDSCUST VALUES (?, ?)")) {
            sql.setString(1, key);
            sql.setBytes(2, bytes);
            sql.executeUpdate();
        } catch (SQLException failure) {
            if ("23505".equals(failure.getSQLState())) {
                throw new DuplicateKeyException(key);
            }
            throw new CicsDataAccessException("KSDSCUST WRITE", failure);
        }
    }
}
