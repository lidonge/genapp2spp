// Derived from IBM CICS GENAPP LGCMAREA. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.spp;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import pilot.PilotFixture;

final class MotorArea {
    private static final DateTimeFormatter DB2_TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd-HH.mm.ss.SSSSSS");
    private static final int[] MOTOR_WIDTHS = {15, 15, 6, 7, 8, 4, 10, 6, 6};
    private static final int[] MOTOR_OFFSETS = {100, 115, 130, 136, 143, 151, 155, 165, 171};
    private static final String[] MOTOR_FIELDS = {
        "MAKE", "MODEL", "VALUE", "REGNUMBER", "COLOUR", "CC", "YEAROFMANUFACTURE", "PREMIUM", "ACCIDENTS"
    };

    private final byte[] image;

    MotorArea(byte[] image) {
        this.image = image;
    }

    String get(int offset, int width) {
        return PilotFixture.read(image, offset, width);
    }

    int number(int offset, int width) {
        long number = Long.parseLong(get(offset, width));
        return (int) (number % (width == 10 ? 1_000_000_000L : 10_000_000L));
    }

    int customerNumber() {
        return number(8, 10);
    }

    int policyNumber() {
        return number(18, 10);
    }

    String revision() {
        return get(48, 26);
    }

    void revision(LocalDateTime revision) {
        PilotFixture.put(image, 48, 26, timestamp(revision));
    }

    static String timestamp(LocalDateTime revision) {
        return DB2_TIMESTAMP.format(revision);
    }

    Object[] motorFields() {
        Object[] motor = new Object[MOTOR_WIDTHS.length];
        for (int index = 0; index < motor.length; index++) {
            int offset = MOTOR_OFFSETS[index];
            int width = MOTOR_WIDTHS[index];
            motor[index] = switch (MOTOR_FIELDS[index]) {
                case "VALUE", "CC", "PREMIUM", "ACCIDENTS" -> number(offset, width);
                default -> get(offset, width);
            };
        }
        return motor;
    }

    void project(ResultSet row) throws SQLException {
        PilotFixture.put(image, 28, 10, row.getString("ISSUEDATE"));
        PilotFixture.put(image, 38, 10, row.getString("EXPIRYDATE"));
        revision(row.getObject("LASTCHANGED", LocalDateTime.class));
        PilotFixture.put(image, 74, 10, PilotFixture.digits(row.getInt("BROKERID"), 10));
        PilotFixture.put(image, 84, 10, row.getString("BROKERSREFERENCE"));
        PilotFixture.put(image, 94, 6, PilotFixture.digits(row.getInt("PAYMENT"), 6));
        for (int index = 0; index < MOTOR_FIELDS.length; index++) {
            String field = MOTOR_FIELDS[index];
            int width = MOTOR_WIDTHS[index];
            String value = switch (field) {
                case "VALUE", "CC", "PREMIUM", "ACCIDENTS" -> PilotFixture.digits(row.getInt(field), width);
                default -> row.getString(field);
            };
            PilotFixture.put(image, MOTOR_OFFSETS[index], width, value);
        }
        PilotFixture.put(image, 177, 5, "FINAL");
    }

    String key() {
        return get(3, 1) + get(8, 10) + get(18, 10);
    }

    byte[] record() {
        String data = key() + get(100, 43);
        return data.getBytes(StandardCharsets.US_ASCII);
    }
}
