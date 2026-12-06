// Derived from IBM CICS GENAPP LGCMAREA. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.spp;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import pilot.PilotFixture;

final class PolicyArea {
    private static final DateTimeFormatter DB2_TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd-HH.mm.ss.SSSSSS");
    enum Layout {
        MOTOR("M", "MOTOR", new Column[] {
            new Column("MAKE", 100, 15), new Column("MODEL", 115, 15), new Column("VALUE", 130, 6, true),
            new Column("REGNUMBER", 136, 7), new Column("COLOUR", 143, 8), new Column("CC", 151, 4, true),
            new Column("YEAROFMANUFACTURE", 155, 10), new Column("PREMIUM", 165, 6, true),
            new Column("ACCIDENTS", 171, 6, true)
        }, 177),
        HOUSE("H", "HOUSE", new Column[] {
            new Column("PROPERTYTYPE", 100, 15), new Column("BEDROOMS", 115, 3, true),
            new Column("VALUE", 118, 8, true), new Column("HOUSENAME", 126, 20),
            new Column("HOUSENUMBER", 146, 4), new Column("POSTCODE", 150, 8)
        }, 158),
        ENDOWMENT("E", "ENDOWMENT", new Column[] {
            new Column("WITHPROFITS", 100, 1), new Column("EQUITIES", 101, 1),
            new Column("MANAGEDFUND", 102, 1), new Column("FUNDNAME", 103, 10),
            new Column("TERM", 113, 2, true), new Column("SUMASSURED", 115, 6, true),
            new Column("LIFEASSURED", 121, 31)
        }, 152),
        COMMERCIAL("C", "COMMERCIAL", new Column[] {
            new Column("ADDRESS", 100, 255),
            new Column("ZIPCODE", 355, 8),
            new Column("LATITUDEN", 363, 11),
            new Column("LONGITUDEW", 374, 11),
            new Column("CUSTOMER", 385, 255),
            new Column("PROPERTYTYPE", 640, 255),
            new Column("FIREPERIL", 895, 4, true),
            new Column("FIREPREMIUM", 899, 8, true),
            new Column("CRIMEPERIL", 907, 4, true),
            new Column("CRIMEPREMIUM", 911, 8, true),
            new Column("FLOODPERIL", 919, 4, true),
            new Column("FLOODPREMIUM", 923, 8, true),
            new Column("WEATHERPERIL", 931, 4, true),
            new Column("WEATHERPREMIUM", 935, 8, true),
            new Column("STATUS", 943, 4, true),
            new Column("REJECTIONREASON", 947, 255)
        }, 1202);

        final String code;
        final String table;
        final Column[] columns;
        final int end;

        Layout(String code, String table, Column[] columns, int end) {
            this.code = code;
            this.table = table;
            this.columns = columns;
            this.end = end;
        }
    }

    record Column(String name, int offset, int width, boolean numeric) {
        Column(String name, int offset, int width) {
            this(name, offset, width, false);
        }
    }

    private final byte[] image;
    final Layout layout;

    PolicyArea(byte[] image, Layout layout) {
        this.image = image;
        this.layout = layout;
    }

    String get(int offset, int width) {
        return PilotFixture.read(image, offset, width);
    }

    int number(int offset, int width) {
        String value = get(offset, width);
        long number = value.isBlank() ? 0 : Long.parseLong(value);
        return (int) (number % 1_000_000_000L);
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

    Object[] childFields() {
        Object[] fields = new Object[layout.columns.length];
        for (int index = 0; index < fields.length; index++) {
            Column column = layout.columns[index];
            fields[index] = column.numeric ? number(column.offset, column.width) : get(column.offset, column.width);
        }
        return fields;
    }

    void project(ResultSet row, String padding, boolean writeFinal) throws SQLException {
        PilotFixture.put(image, 28, 10, row.getString("ISSUEDATE"));
        PilotFixture.put(image, 38, 10, row.getString("EXPIRYDATE"));
        revision(row.getObject("LASTCHANGED", LocalDateTime.class));
        PilotFixture.put(image, 74, 10, PilotFixture.digits(row.getInt("BROKERID"), 10));
        PilotFixture.put(image, 84, 10, row.getString("BROKERSREFERENCE"));
        PilotFixture.put(image, 94, 6, PilotFixture.digits(row.getInt("PAYMENT"), 6));
        for (Column column : layout.columns) {
            String value = column.numeric ? PilotFixture.digits(row.getInt(column.name), column.width)
                                          : row.getString(column.name);
            PilotFixture.put(image, column.offset, column.width, value);
        }
        PilotFixture.put(image, layout.end, padding.length(), padding);
        if (writeFinal) {
            PilotFixture.put(image, layout.end + padding.length(), 5, "FINAL");
        }
    }

    String key() {
        return get(3, 1) + get(8, 10) + get(18, 10);
    }

    byte[] record() {
        String payload = switch (layout) {
            case HOUSE -> get(100, 26) + get(150, 8) + get(126, 9);
            case ENDOWMENT -> get(100, 13) + get(121, 30);
            case MOTOR -> get(100, 43);
            case COMMERCIAL -> get(355, 8) + get(943, 4) + get(385, 31);
        };
        String data = key() + payload;
        return data.getBytes(StandardCharsets.US_ASCII);
    }
}
