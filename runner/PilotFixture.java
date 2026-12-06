// Fixed layouts derived from IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.h2.tools.RunScript;

public final class PilotFixture {
    public static final int BUFFER_LENGTH = 32500;
    public static final String URL = "jdbc:h2:mem:case_;MODE=LEGACY;NON_KEYWORDS=VALUE";
    public static final ObjectMapper JSON = new ObjectMapper();

    private PilotFixture() {}

    public static Connection database(JsonNode input) throws Exception {
        Connection connection = DriverManager.getConnection(URL);
        try {
            try (var ddl = Files.newBufferedReader(Path.of("oracle/schema.sql"))) {
                RunScript.execute(connection, ddl);
            }
            seed(connection, "CUSTOMER", input.path("customers"), 10);
            seed(connection, "POLICY", input.path("policies"), 10);
            seed(connection, "MOTOR", input.path("motors"), 10);
            seed(connection, "HOUSE", input.path("houses"), 7);
            seed(connection, "ENDOWMENT", input.path("endowments"), 9);
            seed(connection, "COMMERCIAL", input.path("commercials"), 20);
            seed(connection, "KSDSCUST", input.path("ksdsCustomer"), 2);
            seed(connection, "KSDSPOLY", input.path("ksdsPolicy"), 2);
            seed(connection, "GENACNTL", input.path("customerControl"), 2);
            seed(connection, "GENASTRT", input.path("startQueue"), 2);
            seed(connection, "GENACOUNT", input.path("counters"), 2);
            seed(connection, "GENAERRS", input.path("errorQueue"), 2);
            seed(connection, "GENASTAT", input.path("statQueue"), 2);
            seed(connection, "CICS_DIAGNOSTICS", input.path("diagnosticQueues"), 3);
            seed(connection, "GENAMETRIC", input.path("metricQueues"), 3);
            if (input.path("rejectCustomerRewrite").asBoolean()) {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("ALTER TABLE KSDSCUST ADD CHECK (SUBSTRING(RECORD_BYTES FROM 1 FOR 1) = X'20')");
                }
            }
            if (input.path("rejectHouseInsert").asBoolean()) {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("ALTER TABLE HOUSE ADD CHECK (BEDROOMS > 0)");
                }
            }
            return connection;
        } catch (Exception failure) {
            connection.close();
            throw failure;
        }
    }

    private static void seed(Connection connection, String table, JsonNode fixtures, int columns) throws SQLException {
        if (fixtures.isEmpty()) {
            return;
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(columns, "?"));
        try (var insert = connection.prepareStatement("INSERT INTO " + table + " VALUES (" + placeholders + ")")) {
            for (JsonNode row : fixtures) {
                if (row.size() != columns) {
                    throw new IllegalArgumentException("Wrong seed column count for " + table);
                }
                for (int column = 0; column < row.size(); column++) {
                    JsonNode field = row.get(column);
                    Object value;
                    if (field.isNull()) {
                        value = null;
                    } else if (field.isNumber()) {
                        value = field.intValue();
                    } else if (column == 1 && table.startsWith("KSDS")) {
                        value = Base64.getDecoder().decode(field.asText());
                    } else {
                        value = field.asText();
                    }
                    insert.setObject(column + 1, value);
                }
                insert.executeUpdate();
            }
        }
    }

    public static List<List<String>> rows(Connection connection, String query) throws SQLException {
        try (var statement = connection.createStatement(); ResultSet rows = statement.executeQuery(query)) {
            var snapshot = new ArrayList<List<String>>();
            while (rows.next()) {
                var row = new ArrayList<String>();
                for (int column = 1; column <= rows.getMetaData().getColumnCount(); column++) {
                    if (rows.getMetaData().getColumnType(column) == java.sql.Types.VARBINARY) {
                        row.add(Base64.getEncoder().encodeToString(rows.getBytes(column)));
                    } else {
                        row.add(rows.getString(column));
                    }
                }
                snapshot.add(row);
            }
            return snapshot;
        }
    }

    public static String read(byte[] image, int start, int width) {
        return new String(image, start, width, StandardCharsets.ISO_8859_1);
    }

    public static void put(byte[] image, int start, int width, String value) {
        String padded = fixed(value == null ? "" : value, width);
        System.arraycopy(padded.getBytes(StandardCharsets.ISO_8859_1), 0, image, start, width);
    }

    public static String fixed(String value, int width) {
        return (value + " ".repeat(width)).substring(0, width);
    }

    public static void initializeLocalArea(byte[] area) {
        Arrays.fill(area, (byte) ' ');
        Arrays.fill(area, 6, 18, (byte) '0');
    }

    public static String digits(long value, int width) {
        return String.format(Locale.ROOT, "%0" + width + "d", value);
    }

    @FunctionalInterface
    public interface Program {
        String run(JsonNode input, byte[] image, Connection connection, ObjectNode response) throws Exception;
    }

    public static void serve(Program program) throws Exception {
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null; ) {
                var request = JSON.readTree(line);
                try (var database = database(request)) {
                    Object result;
                    if (request.has("steps")) {
                        var observations = new ArrayList<Map<String, Object>>();
                        var replies = new ArrayList<byte[]>();
                        for (JsonNode originalStep : request.required("steps")) {
                            ObjectNode step = originalStep.deepCopy();
                            byte[] image = image(step);
                            carry(step, image, replies, "customerFrom", 8, 10);
                            carry(step, image, replies, "policyFrom", 18, 10);
                            carry(step, image, replies, "revisionFrom", 48, 26);
                            if (step.has("menu")) {
                                var menu = (ObjectNode) step.required("menu");
                                if (step.has("customerFrom")) {
                                    String customer = read(image, 8, 10);
                                    menu.put("customerNumber", customer);
                                    if (step.has("edit")) {
                                        ((ObjectNode) step.required("edit")).put("customerNumber", customer);
                                    }
                                }
                                if (step.has("policyFrom")) {
                                    menu.put("policyNumber", read(image, 18, 10));
                                }
                            }
                            observations.add(observe(program, step, image, database));
                            replies.add(image);
                        }
                        result = Map.of("steps", observations);
                    } else {
                        result = observe(program, request, image(request), database);
                    }
                    System.out.println("@RESULT " + JSON.writeValueAsString(result));
                }
            }
        }
    }

    private static byte[] image(JsonNode input) {
        byte[] image = Base64.getDecoder().decode(input.required("commarea").asText());
        int length = input.required("length").intValue();
        if (image.length != BUFFER_LENGTH || length < 0 || length > image.length) {
            throw new IllegalArgumentException("Invalid pilot COMMAREA length");
        }
        return image;
    }

    private static void carry(JsonNode step, byte[] image, List<byte[]> replies, String from, int offset, int length) {
        if (step.has(from)) {
            byte[] earlier = replies.get(step.required(from).intValue());
            System.arraycopy(earlier, offset, image, offset, length);
        }
    }

    private static Map<String, Object> observe(Program program, JsonNode request, byte[] image,
                                                Connection database) throws Exception {
        var response = JSON.createObjectNode();
        String abend = program.run(request, image, database, response);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("commarea", Base64.getEncoder().encodeToString(image));
        result.put("abend", abend);
        for (String table : List.of("CUSTOMER", "CUSTOMER_SECURE", "POLICY", "MOTOR", "KSDSCUST", "KSDSPOLY")) {
            result.put(table, rows(database, "SELECT * FROM " + table + " ORDER BY 1"));
        }
        result.put("HOUSE", rows(database, "SELECT * FROM HOUSE ORDER BY 1"));
        result.put("ENDOWMENT", rows(database, "SELECT * FROM ENDOWMENT ORDER BY 1"));
        result.put("COMMERCIAL", rows(database, "SELECT * FROM COMMERCIAL ORDER BY 1"));
        if (response.has("menu")) {
            result.put("menu", response.required("menu"));
        }
        String name = request.required("program").asText();
        if (name.equals("LGTESTC1") || name.equals("LGICVS01") || name.equals("LGSETUP")) {
            result.put("GENACNTL", rows(database, "SELECT * FROM GENACNTL ORDER BY ITEM_NUMBER"));
        }
        if (response.has("lookup")) {
            result.put("lookup", response.required("lookup"));
        }
        if (name.equals("LGASTAT1") || name.equals("LGSETUP") || name.equals("LGWEBST5")) {
            result.put("GENASTRT", rows(database, "SELECT * FROM GENASTRT ORDER BY ITEM_NUMBER"));
            result.put("GENACOUNT", rows(database, "SELECT * FROM GENACOUNT ORDER BY COUNTER_KEY"));
        }
        if (name.equals("LGSETUP")) {
            result.put("GENAERRS", rows(database, "SELECT * FROM GENAERRS ORDER BY ITEM_NUMBER"));
            result.put("GENASTAT", rows(database, "SELECT * FROM GENASTAT ORDER BY ITEM_NUMBER"));
        }
        if (name.equals("LGSTSQ")) {
            result.put("GENAERRS", rows(database, "SELECT * FROM GENAERRS ORDER BY ITEM_NUMBER"));
            result.put("CICS_DIAGNOSTICS", rows(database, "SELECT * FROM CICS_DIAGNOSTICS ORDER BY QUEUE_KEY, ITEM_NUMBER"));
        }
        if (name.equals("LGWEBST5")) {
            result.put("GENAMETRIC", rows(database, "SELECT * FROM GENAMETRIC ORDER BY QUEUE_KEY, ITEM_NUMBER"));
            result.put("GENAREFRESH", rows(database, "SELECT * FROM GENAREFRESH ORDER BY TRANSACTION_ID, DELAY_SECONDS"));
        }
        return result;
    }
}
