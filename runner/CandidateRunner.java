// Customer data projection derived from IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.spp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import pilot.CustomerMenuArea;
import pilot.PolicyMenuArea;
import pilot.PilotFixture;
import pilot.LookupHarness;

public final class CandidateRunner {
    private static final Map<String, Integer> RETURN_CODES = Map.of(
        "Ok", 0, "NoData", 1, "Stale", 2, "MissingCustomer", 70, "FileWriteError", 80,
        "FileReadError", 81, "FileRewriteError", 82, "SqlError", 90, "ShortArea", 98, "Unsupported", 99);

    private static final Map<String, String> ENTRY = Map.of(
        "LGACUS01", "addCustomer", "LGICUS01", "inquireCustomer", "LGAPOL01", "addPolicy",
        "LGUCUS01", "updateCustomer",
        "LGIPOL01", "inquirePolicy", "LGUPOL01", "updatePolicy", "LGDPOL01", "deletePolicy");

    private static final String[] CONTACT_COLUMNS = {
        "FIRSTNAME", "LASTNAME", "DATEOFBIRTH", "HOUSENAME", "HOUSENUMBER", "POSTCODE",
        "PHONEMOBILE", "PHONEHOME", "EMAILADDRESS"
    };
    private static final int[] CONTACT_WIDTHS = {10, 20, 10, 20, 4, 8, 20, 20, 100};
    private static final String CONTACT_ASSIGNMENTS = String.join(" = ?, ", CONTACT_COLUMNS) + " = ?";

    private final ScenarioRunner scenarios = new ScenarioRunner();

    public static void main(String[] args) throws Exception {
        var candidate = new CandidateRunner();
        PilotFixture.serve(candidate::run);
    }

    private String run(JsonNode input, byte[] image, Connection database, ObjectNode response) throws Exception {
        String program = input.required("program").asText();
        int length = input.required("length").intValue();
        database.setAutoCommit(false);
        String abend = switch (program) {
            case "LGWEBST5" -> monitorRefresh(input, database);
            case "LGSTSQ" -> diagnosticQueue(input, image, database, response, length);
            case "LGSETUP" -> setupGenapp(input, database, response);
            case "LGIPVS01" -> policyKeyLookup(input, image, database, response);
            case "LGICVS01" -> customerKeyLookup(input, image, database, response);
            case "LGASTAT1" -> countTransaction(input, image, database, length);
            case "LGTESTC1" -> customerMenu(input, image, database, response.putArray("menu"));
            case "LGTESTP1" -> policyMenu(input, image, database, response.putArray("menu"), PolicyMenuArea.MOTOR);
            case "LGTESTP2" -> policyMenu(input, image, database, response.putArray("menu"), PolicyMenuArea.ENDOWMENT);
            case "LGTESTP4" -> policyMenu(input, image, database, response.putArray("menu"), PolicyMenuArea.COMMERCIAL);
            case "LGTESTP3" -> policyMenu(input, image, database, response.putArray("menu"), PolicyMenuArea.HOUSE);
            case "LGUCDB01" -> updateCustomer(image, database, length);
            case "LGUCVS01" -> rewriteCustomer(image, database);
            default -> runEntry(program, image, database, length, input);
        };
        return finish(database, abend);
    }

    private String runEntry(String program, byte[] image, Connection database, int length, JsonNode input) throws Exception {
        String scenario = ENTRY.get(program);
        if (scenario == null) {
            throw new IllegalArgumentException("Unsupported S++ program " + program);
        }
        String identifier = PilotFixture.read(image, 0, 6);
        String kind = kind(program, identifier);
        var entry = entry(scenario, length, kind);
        String decision = entry.required("decision").asText();
        if (decision.equals("Abend")) {
            return "LGCA";
        }
        writeStatus(image, entry);
        if (entry.required("clearPolicyCount").asBoolean()) {
            PilotFixture.put(image, 90, 3, PilotFixture.digits(0, 3));
        }
        if (entry.required("uppercaseRequest").asBoolean()) {
            PilotFixture.put(image, 0, 6, identifier.toUpperCase(Locale.ROOT));
        }
        if (!decision.equals("Continue")) {
            return "";
        }
        var policy = new PolicyArea(image, switch (kind) {
            case "House" -> PolicyArea.Layout.HOUSE;
            case "Endowment" -> PolicyArea.Layout.ENDOWMENT;
            case "Commercial" -> PolicyArea.Layout.COMMERCIAL;
            default -> PolicyArea.Layout.MOTOR;
        });
        return switch (program) {
            case "LGICUS01" -> {
                inquireCustomer(image, database);
                yield "";
            }
            case "LGACUS01" -> addCustomer(image, database);
            case "LGUCUS01" -> updateCustomer(image, database, PilotFixture.BUFFER_LENGTH);
            case "LGAPOL01" -> addPolicy(image, policy, database, kind, clock(input));
            case "LGIPOL01" -> {
                inquirePolicy(image, policy, database, kind);
                yield "";
            }
            case "LGUPOL01" -> updatePolicy(image, policy, database, kind, clock(input));
            case "LGDPOL01" -> {
                deletePolicy(image, policy, database);
                yield "";
            }
            default -> throw new IllegalArgumentException("Unsupported S++ program " + program);
        };
    }

    private String monitorRefresh(JsonNode input, Connection database) throws Exception {
        var counterRows = PilotFixture.rows(database, "SELECT COUNTER_KEY, TALLY FROM GENACOUNT");
        var counters = new java.util.HashMap<String, Long>();
        for (var row : counterRows) {
            counters.put(row.get(0).stripTrailing(), Long.parseLong(row.get(1)));
        }
        var previousRows = PilotFixture.rows(database, "SELECT QUEUE_KEY, RECORD_TEXT FROM GENAMETRIC WHERE ITEM_NUMBER = 1");
        var previous = new java.util.HashMap<String, String>();
        for (var row : previousRows) {
            previous.put(row.get(0), row.get(1));
        }
        var now = clock(input).toLocalTime();
        String time = now.format(DateTimeFormatter.ofPattern("HHmmss", Locale.ROOT));
        int oldTime = java.time.LocalTime.parse(previous.getOrDefault("GENA000V", "120000"),
                                                DateTimeFormatter.ofPattern("HHmmss", Locale.ROOT)).toSecondOfDay();
        long interval = monitorDelta(now.toSecondOfDay(), oldTime, 1_000_000);
        writeMetric(database, "GENA000V", time, PilotFixture.digits(interval, 6));
        update(database, "INSERT INTO GENAREFRESH VALUES ('SSST', 60)");

        long current = 0;
        long workingPrevious = 0;
        var totals = PilotFixture.JSON.createObjectNode().put("success", 0).put("inquiries", 0)
            .put("additions", 0).put("updates", 0).put("deletions", 0);
        for (String line : Files.readAllLines(Path.of("app", "GENA-monitor.tsv"))) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            String[] definition = line.split("\t");
            current = counters.getOrDefault(definition[0], current);
            if (!definition[2].equals("-")) {
                var request = PilotFixture.JSON.createObjectNode();
                request.putObject("monitorCounter").put("operation", definition[2]).put("value", current);
                request.set("monitorTotals", totals);
                totals = (ObjectNode) scenarios.invoke("accumulateMonitorCount", request).required("monitorTotals");
            }
            if (!definition[1].equals("-")) {
                workingPrevious = rateQueue(database, previous, definition[1], current, workingPrevious);
            }
        }
        String[] aggregates = {"success", "inquiries", "additions", "updates", "deletions"};
        for (int index = 0; index < aggregates.length; index++) {
            workingPrevious = rateQueue(database, previous, "GENAX0" + index + "V",
                                        totals.required(aggregates[index]).asLong(), workingPrevious);
        }
        return "";
    }

    private long rateQueue(Connection database, Map<String, String> previous, String key, long current,
                           long previousWorking) throws Exception {
        long count = Math.abs(current % 1_000_000_000L);
        long old = previous.containsKey(key) ? Long.parseLong(previous.get(key).strip()) : previousWorking;
        long difference = monitorDelta(count, old, 1_000_000_000L);
        writeMetric(database, key, PilotFixture.digits(count, 9), PilotFixture.digits(old, 9),
                    PilotFixture.digits(difference, 9));
        return difference;
    }

    private long monitorDelta(long current, long previous, long modulus) throws Exception {
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("monitorMetric").put("current", current).put("previous", previous).put("modulus", modulus);
        request.putObject("monitorDelta");
        return scenarios.invoke("measureMonitorDelta", request).required("monitorDelta").required("difference").asLong();
    }

    private static void writeMetric(Connection database, String key, String... items) throws Exception {
        update(database, "DELETE FROM GENAMETRIC WHERE QUEUE_KEY = ?", key);
        for (int index = 0; index < items.length; index++) {
            update(database, "INSERT INTO GENAMETRIC VALUES (?, ?, ?)", key, index + 1, items[index]);
        }
    }

    private String diagnosticQueue(JsonNode input, byte[] image, Connection database,
                                   ObjectNode reply, int length) throws Exception {
        boolean linked = !input.path("invokingProgram").asText("").isBlank();
        String data = linked ? PilotFixture.read(image, 0, 90) : input.path("diagnosticPayload").asText("");
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("diagnosticFacts").put("payloadLength", linked ? length : data.length())
            .put("queueOverride", data.startsWith("Q=")).put("linked", linked);
        request.putObject("diagnosticDecision");
        var decision = scenarios.invoke("writeDiagnostic", request).required("diagnosticDecision");
        String queue = "GENAERRS";
        if (decision.required("queueOverride").asBoolean()) {
            queue = "GENA" + data.substring(2, 6);
            data = data.substring(7);
        }
        String record = PilotFixture.fixed(PilotFixture.fixed(input.path("systemId").asText(""), 4) + " " + data,
                                           decision.required("recordLength").asInt());
        appendDiagnostic(database, "TD:CSMT", record);
        if (input.path("diagnosticQueueAvailable").asBoolean(true)) {
            if (queue.equals("GENAERRS")) {
                update(database, "INSERT INTO GENAERRS SELECT COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? FROM GENAERRS", record);
            } else {
                appendDiagnostic(database, "TS:" + queue, record);
            }
        }
        if (decision.required("acknowledge").asBoolean()) {
            reply.put("lookup", " ");
        }
        return "";
    }

    private static void appendDiagnostic(Connection database, String queue, String record) throws Exception {
        update(database, "INSERT INTO CICS_DIAGNOSTICS SELECT ?, COALESCE(MAX(ITEM_NUMBER), 0) + 1, ? "
                         + "FROM CICS_DIAGNOSTICS WHERE QUEUE_KEY = ?", queue, record, queue);
    }

    private String setupGenapp(JsonNode input, Connection database, ObjectNode reply) throws Exception {
        String supplied = input.path("lastCustomer").asText("");
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("setupRequest").put("hasLastCustomer", !supplied.isEmpty())
            .put("requestedLastCustomer", supplied.isEmpty() ? 0 : Long.parseLong(supplied));
        request.putObject("setupDecision");
        var decision = scenarios.invoke("setupGenapp", request).required("setupDecision");
        long first = decision.required("firstCustomer").asLong();
        long last = decision.required("lastCustomer").asLong();
        var labels = menuMessages("customer");
        for (String table : List.of("GENAERRS", "GENASTRT", "GENASTAT", "GENACNTL")) {
            update(database, "DELETE FROM " + table);
        }
        String high = labels.getProperty("ControlHigh") + PilotFixture.digits(last, 10);
        writeControlItem(database, 1, PilotFixture.fixed(labels.getProperty("ControlHeader"), 20));
        writeControlItem(database, 2, labels.getProperty("ControlLow") + PilotFixture.digits(first, 10));
        writeControlItem(database, 3, high);
        if (input.path("counterAvailable").asBoolean(true)) {
            for (String name : Files.readAllLines(Path.of("app", "GENA-counters.txt"))) {
                if (!name.startsWith("#") && !name.isBlank()) {
                    String key = PilotFixture.fixed(name, 16);
                    update(database, "DELETE FROM GENACOUNT WHERE COUNTER_KEY = ?", key);
                    update(database, "INSERT INTO GENACOUNT VALUES (?, ?)", key, name.equals("GENACUSTNUM") ? last : 0);
                }
            }
        }
        reply.put("lookup", high);
        return "";
    }

    private String policyKeyLookup(JsonNode input, byte[] image, Connection database, ObjectNode reply) throws Exception {
        boolean linked = LookupHarness.linked(input);
        String criteria = linked ? PilotFixture.read(image, 0, 11) : input.required("partialPolicyKey").asText();
        String type = criteria.substring(0, 1);
        String start = type + PilotFixture.digits(Long.parseLong(criteria.substring(1)), 10);
        var request = PilotFixture.JSON.createObjectNode();
        var facts = request.putObject("policyLookupFacts").put("requiredType", type)
            .put("actualType", "").put("customer", 0).put("policy", 0);
        request.putObject("policyLookupDecision");
        try (var query = database.prepareStatement(
                "SELECT RECORD_BYTES FROM KSDSPOLY WHERE RECORD_KEY >= ? ORDER BY RECORD_KEY FETCH FIRST ROW ONLY")) {
            query.setString(1, start);
            try (var rows = query.executeQuery()) {
                boolean found = rows.next();
                facts.put("found", found);
                if (found) {
                    byte[] record = rows.getBytes(1);
                    facts.put("actualType", PilotFixture.read(record, 0, 1));
                    facts.put("customer", Long.parseLong(PilotFixture.read(record, 1, 10)));
                    facts.put("policy", Long.parseLong(PilotFixture.read(record, 11, 10)));
                }
            }
        }
        var decision = scenarios.invoke("resolvePolicyKey", request).required("policyLookupDecision");
        var messages = localeMessages("policy-lookup-en.properties");
        String result = messages.getProperty(decision.required("result").asText())
            + decision.required("type").asText()
            + PilotFixture.digits(decision.required("customer").asLong(), 10)
            + PilotFixture.digits(decision.required("policy").asLong(), 10);
        if (linked) {
            PilotFixture.put(image, 0, 90, result);
        } else {
            reply.put("lookup", PilotFixture.fixed(result, 80));
        }
        return "";
    }

    private String customerKeyLookup(JsonNode input, byte[] image, Connection database, ObjectNode reply) throws Exception {
        var labels = menuMessages("customer");
        String lowLabel = labels.getProperty("ControlLow");
        String highLabel = labels.getProperty("ControlHigh");
        var controls = PilotFixture.rows(database, "SELECT ITEM_NUMBER, RECORD_TEXT FROM GENACNTL ORDER BY ITEM_NUMBER");
        var request = PilotFixture.JSON.createObjectNode();
        var facts = request.putObject("customerRangeFacts")
            .put("queueMissing", controls.isEmpty() || !controls.getFirst().getFirst().equals("1"))
            .put("lowFound", false).put("highFound", false).put("low", 0).put("high", 0)
            .put("fraction", LookupHarness.fraction(input));
        request.putObject("customerRangeDecision");
        int expectedItem = 1;
        for (var record : controls) {
            if (Integer.parseInt(record.getFirst()) != expectedItem++) {
                break;
            }
            if (expectedItem == 2) {
                continue;
            }
            String text = record.get(1);
            if (text.startsWith("LOW CUSTOMER")) {
                facts.put("lowFound", true).put("low", Long.parseLong(text.substring(13, 23)));
            } else if (text.startsWith("HIGH CUSTOMER")) {
                facts.put("highFound", true).put("high", Long.parseLong(text.substring(14, 24)));
            }
        }
        var plan = scenarios.invoke("chooseCustomerRange", request).required("customerRangeDecision");
        int next = controls.isEmpty() ? 1 : Integer.parseInt(controls.getLast().getFirst()) + 1;
        if (plan.required("addHeader").asBoolean()) {
            writeControlItem(database, next++, PilotFixture.fixed(labels.getProperty("ControlHeader"), 20));
        }
        if (plan.required("addLow").asBoolean()) {
            writeControlItem(database, next++, lowLabel + PilotFixture.digits(plan.required("low").asLong(), 10));
        }
        if (plan.required("addHigh").asBoolean()) {
            writeControlItem(database, next, highLabel + PilotFixture.digits(plan.required("high").asLong(), 10));
        }
        long selected = plan.required("start").asLong();
        var resultRequest = PilotFixture.JSON.createObjectNode();
        var read = resultRequest.putObject("customerKeyFacts").put("requested", selected).put("observed", 0);
        resultRequest.putObject("customerKeyDecision");
        try (var query = database.prepareStatement(
                "SELECT RECORD_BYTES FROM KSDSCUST WHERE RECORD_KEY >= ? ORDER BY RECORD_KEY FETCH FIRST ROW ONLY")) {
            query.setString(1, PilotFixture.digits(selected, 10));
            try (var rows = query.executeQuery()) {
                boolean found = rows.next();
                read.put("found", found);
                if (found) {
                    read.put("observed", Long.parseLong(PilotFixture.read(rows.getBytes(1), 0, 10)));
                }
            }
        }
        long number = scenarios.invoke("finishCustomerKey", resultRequest)
            .required("customerKeyDecision").required("selected").asLong();
        String result = highLabel + PilotFixture.digits(number, 10);
        if (LookupHarness.linked(input)) {
            PilotFixture.put(image, 0, 84, result);
        } else {
            reply.put("lookup", result);
        }
        return "";
    }

    private String countTransaction(JsonNode input, byte[] image, Connection database, int length) throws Exception {
        boolean missing = !input.path("startReadError").asBoolean()
            && PilotFixture.rows(database, "SELECT 1 FROM GENASTRT WHERE ITEM_NUMBER = 1").isEmpty();
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("statisticsFacts")
            .put("eventAvailable", input.hasNonNull("eventCode"))
            .put("queueMissing", missing)
            .put("areaLength", length)
            .put("eventRequest", PilotFixture.fixed(input.path("eventRequest").asText(""), 6))
            .put("eventCode", PilotFixture.fixed(input.path("eventCode").asText(""), 2))
            .put("areaRequest", PilotFixture.read(image, 0, 6))
            .put("areaCode", PilotFixture.read(image, 6, 2));
        request.putObject("statisticsDecision");
        var decision = scenarios.invoke("countTransaction", request).required("statisticsDecision");
        if (decision.required("initializeQueue").asBoolean()) {
            String record = clock(input).format(DateTimeFormatter.ofPattern("ddMMuuuu  HHmmss", Locale.ROOT));
            update(database, "INSERT INTO GENASTRT VALUES (1, ?)", record);
        }
        if (decision.required("count").asBoolean() && input.path("counterAvailable").asBoolean(true)) {
            String key = "GENA" + decision.required("request").asText() + decision.required("code").asText() + "    ";
            update(database, "UPDATE GENACOUNT SET TALLY = TALLY + 1 WHERE COUNTER_KEY = ?", key);
        }
        return "";
    }

    private String customerMenu(JsonNode input, byte[] image, Connection database, ArrayNode replies) throws Exception {
        PilotFixture.initializeLocalArea(image);
        var fields = CustomerMenuArea.requestFields(input.required("menu"));
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("customerMenuRequest").set("option", fields.required("option"));
        request.putObject("customerMenuDecision");
        String action = scenarios.invoke("chooseCustomerAction", request)
            .required("customerMenuDecision").required("action").asText();
        Properties messages = menuMessages("customer");
        if (action.equals("Inquire") || action.equals("Update")) {
            PilotFixture.put(image, 0, 6, "01ICUS");
            PilotFixture.put(image, 8, 10, fields.required("customerNumber").asText());
            String abend = runEntry("LGICUS01", image, database, PilotFixture.BUFFER_LENGTH, input);
            if (!abend.isEmpty()) {
                return abend;
            }
            boolean missing = positiveReturnCode(image);
            if (!missing) {
                for (var contact : CustomerMenuArea.Contact.values()) {
                    fields.put(contact.field, PilotFixture.read(image, contact.areaOffset, contact.width));
                }
            }
            replyToCustomer("Inquire", missing, false, image, database, replies, fields, messages);
            if (missing || action.equals("Inquire")) {
                return "";
            }
            fields = CustomerMenuArea.requestFields(input.required("edit"));
        }
        if (action.equals("Invalid")) {
            replyToCustomer(action, false, false, image, database, replies, fields, messages);
            return "";
        }
        boolean adding = action.equals("Add");
        PilotFixture.put(image, 0, 6, adding ? "01ACUS" : "01UCUS");
        PilotFixture.put(image, 8, 10, adding ? "0000000000" : fields.required("customerNumber").asText());
        CustomerMenuArea.prepareWrite(image, fields);
        String abend = runEntry(adding ? "LGACUS01" : "LGUCUS01", image, database, PilotFixture.BUFFER_LENGTH, input);
        if (abend.isEmpty()) {
            boolean failed = positiveReturnCode(image);
            if (!failed) {
                fields.put("customerNumber", PilotFixture.read(image, 8, 10)).put("option", " ");
            }
            replyToCustomer(action, false, failed, image, database, replies, fields, messages);
        }
        return abend;
    }

    private static boolean positiveReturnCode(byte[] image) {
        return Integer.parseInt(PilotFixture.read(image, 6, 2)) > 0;
    }

    private static Properties menuMessages(String menu) throws Exception {
        return localeMessages(menu + "-menu-en.properties");
    }

    private static Properties localeMessages(String filename) throws Exception {
        var messages = new Properties();
        try (var locale = Files.newBufferedReader(Path.of("app/locale", filename))) {
            messages.load(locale);
        }
        return messages;
    }

    private String policyMenu(JsonNode input, byte[] image, Connection database, ArrayNode replies,
                              PolicyMenuArea layout) throws Exception {
        boolean house = layout == PolicyMenuArea.HOUSE;
        boolean endowment = layout == PolicyMenuArea.ENDOWMENT;
        boolean commercial = layout == PolicyMenuArea.COMMERCIAL;
        String suffix = commercial ? "COM" : endowment ? "END" : house ? "HOU" : "MOT";
        String finishScenario = commercial ? "finishCommercialPolicyAction"
            : endowment ? "finishEndowmentPolicyAction" : house ? "finishHousePolicyAction" : "finishPolicyAction";
        PilotFixture.initializeLocalArea(image);
        var fields = layout.request(input.required("menu"));
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("policyMenuRequest").set("option", fields.required("option"));
        request.putObject("policyMenuDecision");
        String action = scenarios.invoke(commercial ? "chooseCommercialPolicyAction" : "choosePolicyAction", request)
            .required("policyMenuDecision").required("action").asText();
        Properties messages = menuMessages(commercial ? "commercial" : endowment ? "endowment" : house ? "house" : "motor");
        if (action.equals("Inquire") || action.equals("Update")) {
            if (commercial) {
                prepareCommercialInquiry(image, fields);
            } else {
                PilotFixture.put(image, 0, 6, "01I" + suffix);
                layout.select(image, fields);
            }
            String abend = runEntry("LGIPOL01", image, database, PilotFixture.BUFFER_LENGTH, input);
            if (!abend.isEmpty()) {
                return abend;
            }
            boolean missing = positiveReturnCode(image);
            if (!missing) {
                layout.project(image, fields);
            }
            replyToPolicy("Inquire", image, database, replies, fields, messages, layout, finishScenario);
            if (missing || action.equals("Inquire")) {
                return "";
            }
            fields = layout.request(input.required("edit"));
        }
        String backend = switch (action) {
            case "Add" -> "LGAPOL01";
            case "Delete" -> "LGDPOL01";
            case "Update" -> "LGUPOL01";
            default -> "";
        };
        if (backend.isEmpty()) {
            replyToPolicy(action, image, database, replies, fields, messages, layout, finishScenario);
            return "";
        }
        PilotFixture.put(image, 0, 6, (switch (action) {
            case "Add" -> "01A";
            case "Delete" -> "01D";
            default -> "01U";
        }) + suffix);
        if (action.equals("Delete")) {
            layout.select(image, fields);
        } else {
            layout.prepareWrite(image, fields);
        }
        String abend = runEntry(backend, image, database, PilotFixture.BUFFER_LENGTH, input);
        if (abend.isEmpty()) {
            if (!positiveReturnCode(image) && !action.equals("Delete")) {
                layout.setAssignedKeys(image, fields, action.equals("Add"));
            }
            replyToPolicy(action, image, database, replies, fields, messages, layout, finishScenario);
        }
        return abend;
    }

    private static boolean hasCommercialCriterion(JsonNode field) {
        String value = field.asText().strip();
        return !value.isEmpty() && value.chars().anyMatch(character -> character != '0' && character != 0);
    }

    private void prepareCommercialInquiry(byte[] image, ObjectNode fields) throws Exception {
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("commercialCriteria")
            .put("customerKey", hasCommercialCriterion(fields.required("customerNumber")))
            .put("policyKey", hasCommercialCriterion(fields.required("policyNumber")))
            .put("postcode", hasCommercialCriterion(fields.required("postcode")));
        request.putObject("commercialDecision");
        String selection = scenarios.invoke("selectCommercialInquiry", request)
            .required("commercialDecision").required("inquiry").asText();
        String identifier = switch (selection) {
            case "BothKeys" -> "01ICOM";
            case "PolicyKey" -> "02ICOM";
            case "CustomerKey" -> "03ICOM";
            case "Postcode" -> "05ICOM";
            default -> "";
        };
        PilotFixture.put(image, 0, 6, identifier);
        PolicyMenuArea.COMMERCIAL.selectCommercial(image, fields, selection);
    }

    private void replyToPolicy(String action, byte[] image, Connection database, ArrayNode replies,
                               ObjectNode fields, Properties messages, PolicyMenuArea layout,
                               String finishScenario) throws Exception {
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("policyMenuReply").put("action", action)
            .put("failed", positiveReturnCode(image)).put("missingCustomer", PilotFixture.read(image, 6, 2).equals("70"));
        request.putObject("policyMenuDecision");
        var decision = scenarios.invoke(finishScenario, request).required("policyMenuDecision");
        if (decision.required("rollback").asBoolean()) {
            database.rollback();
        }
        if (decision.required("clearDeletedFacts").asBoolean()) {
            layout.clearDeletedFacts(fields);
        }
        if (decision.required("clearOption").asBoolean()) {
            fields.put("option", " ");
        }
        replies.add(fields.put("message", messages.getProperty(decision.required("message").asText())));
        if (decision.required("repeatReply").asBoolean()) {
            replies.add(fields);
        }
        if (decision.required("resetArea").asBoolean()) {
            PilotFixture.initializeLocalArea(image);
        }
    }

    private void replyToCustomer(String action, boolean inquiryFailed, boolean writeFailed, byte[] image,
                                 Connection database, ArrayNode replies, ObjectNode fields, Properties messages) throws Exception {
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("customerMenuReply").put("action", action)
            .put("inquiryFailed", inquiryFailed).put("writeFailed", writeFailed);
        request.putObject("customerMenuDecision");
        var decision = scenarios.invoke("finishCustomerAction", request).required("customerMenuDecision");
        if (decision.required("rollback").asBoolean()) {
            database.rollback();
        }
        if (decision.required("recordCustomer").asBoolean()) {
            writeCustomerControl(database, PilotFixture.read(image, 8, 10), messages);
        }
        replies.add(fields.put("message", messages.getProperty(decision.required("message").asText())));
        if (decision.required("resetArea").asBoolean()) {
            PilotFixture.initializeLocalArea(image);
        }
    }

    private static void writeCustomerControl(Connection database, String number, Properties messages) throws SQLException {
        String high = messages.getProperty("ControlHigh");
        var queue = PilotFixture.rows(database, "SELECT * FROM GENACNTL ORDER BY ITEM_NUMBER");
        int expected = 1;
        for (var row : queue) {
            int item = Integer.parseInt(row.get(0));
            if (item != expected++) {
                break;
            }
            if (item > 1 && row.get(1).startsWith(high.substring(0, high.length() - 1))) {
                writeControlItem(database, item, high + number);
                return;
            }
        }
        int nextItem = queue.isEmpty() ? 1 : Integer.parseInt(queue.getLast().get(0)) + 1;
        writeControlItem(database, nextItem, PilotFixture.fixed(messages.getProperty("ControlHeader"), 20));
        writeControlItem(database, nextItem + 1, messages.getProperty("ControlLow") + number);
        writeControlItem(database, nextItem + 2, high + number);
    }

    private static void writeControlItem(Connection database, int item, String text) throws SQLException {
        try (var write = database.prepareStatement("MERGE INTO GENACNTL VALUES (?, ?)")) {
            write.setInt(1, item);
            write.setString(2, text);
            write.executeUpdate();
        }
    }

    private static String finish(Connection database, String abend) throws SQLException {
        if (abend.isEmpty()) {
            database.commit();
        } else {
            database.rollback();
        }
        return abend;
    }

    private static LocalDateTime clock(JsonNode input) {
        return LocalDateTime.parse(input.path("clock").asText("2026-12-04T12:00:00.123456"));
    }

    private JsonNode entry(String scenario, int length, String kind) throws Exception {
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("entryFacts").put("areaLength", length).put("requestKind", kind);
        request.putObject("entryDecision");
        return scenarios.invoke(scenario, request).required("entryDecision");
    }

    private static String kind(String program, String identifier) {
        if (program.equals("LGUCUS01")) {
            return identifier.equals("01UCUS") ? "CustomerUpdate" : "Other";
        }
        String prefix = switch (program) {
            case "LGAPOL01" -> "01A";
            case "LGIPOL01" -> "01I";
            case "LGUPOL01" -> "01U";
            case "LGDPOL01" -> "01D";
            default -> "";
        };
        String request = (program.equals("LGDPOL01") || program.equals("LGIPOL01"))
            ? identifier.toUpperCase(Locale.ROOT) : identifier;
        if (program.equals("LGIPOL01") && List.of("02ICOM", "03ICOM", "05ICOM").contains(request)) {
            return "Commercial";
        }
        if (!request.startsWith(prefix) || prefix.isEmpty()) {
            return "Other";
        }
        return switch (request.substring(3)) {
            case "MOT" -> "Motor";
            case "END" -> "Endowment";
            case "HOU" -> "House";
            case "COM" -> "Commercial";
            default -> "Other";
        };
    }

    private JsonNode store(String scenario, String sql, String file, String kind,
                           int length, boolean matchingRevision) throws Exception {
        var request = PilotFixture.JSON.createObjectNode();
        request.putObject("storeFacts")
            .put("sql", sql).put("file", file).put("requestKind", kind)
            .put("areaLength", length).put("matchingRevision", matchingRevision);
        request.putObject("storeDecision");
        return scenarios.invoke(scenario, request).required("storeDecision");
    }

    private JsonNode store(String scenario, String sql, String file) throws Exception {
        return store(scenario, sql, file, "Other", PilotFixture.BUFFER_LENGTH, false);
    }

    private static void readContact(byte[] image, Object[] values) {
        int offset = 18;
        for (int field = 0; field < CONTACT_COLUMNS.length; field++) {
            if (offset == 90) {
                offset += 3;
            }
            values[field] = PilotFixture.read(image, offset, CONTACT_WIDTHS[field]);
            offset += CONTACT_WIDTHS[field];
        }
    }

    private String addCustomer(byte[] image, Connection database) throws Exception {
        String status;
        int id = 0;
        Object[] values = new Object[CONTACT_COLUMNS.length];
        readContact(image, values);
        try {
            id = insertKey(database, "INSERT INTO CUSTOMER (" + String.join(", ", CONTACT_COLUMNS)
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", values);
            status = "Success";
        } catch (SQLException failure) {
            status = "Error";
        }
        var insertion = store("customerInsertResult", status, "Success");
        writeStatus(image, insertion);
        if (!insertion.required("applyChanges").asBoolean()) {
            return "";
        }
        String key = PilotFixture.digits(id, 10);
        PilotFixture.put(image, 8, 10, key);
        status = update(database, "INSERT INTO KSDSCUST VALUES (?, ?)", key, Arrays.copyOfRange(image, 8, 233));
        var vsam = store("customerVsamResult", "Success", status);
        writeStatus(image, vsam);
        if (vsam.required("decision").asText().equals("Abend")) {
            return "LGV0";
        }
        status = update(database,
            "INSERT INTO CUSTOMER_SECURE (CUSTOMERNUMBER, CUSTOMERPASS, STATE_INDICATOR, PASS_CHANGES) VALUES (?, ?, ?, ?)",
            id, "5732fec825535eeafb8fac50fee3a8aa", "N", 0);
        store("securityInsertResult", status, "Success"); // Private linked-area outcome stays private.
        return "";
    }

    private String updateCustomer(byte[] image, Connection database, int length) throws Exception {
        var entry = entry("customerDbUpdateEntry", length, "Other");
        if (entry.required("decision").asText().equals("Abend")) {
            return "LGCA";
        }
        Object[] values = new Object[CONTACT_COLUMNS.length + 1];
        readContact(image, values);
        values[CONTACT_COLUMNS.length] = customerDbKey(image);
        String sql = update(database, "UPDATE CUSTOMER SET " + CONTACT_ASSIGNMENTS
            + " WHERE CUSTOMERNUMBER = ?", values);
        writeStatus(image, store("customerUpdateResult", sql, "Success"));
        return rewriteCustomer(image, database);
    }

    private String rewriteCustomer(byte[] image, Connection database) throws Exception {
        String key = PilotFixture.read(image, 8, 10);
        String read = "Error";
        try (var sql = database.prepareStatement("SELECT RECORD_KEY FROM KSDSCUST WHERE RECORD_KEY = ? FOR UPDATE")) {
            sql.setString(1, key);
            try (var rows = sql.executeQuery()) {
                read = rows.next() ? "Success" : "NoRow";
            }
        } catch (SQLException failure) {
            // The S++ scenario maps the file result to the COMMAREA code.
        }
        var readDecision = store("customerVsamRead", "Success", read);
        if (readDecision.required("decision").asText().equals("Abend")) {
            writeStatus(image, readDecision);
            return "LGV1";
        }
        String rewrite = update(database, "UPDATE KSDSCUST SET RECORD_BYTES = ? WHERE RECORD_KEY = ?",
            Arrays.copyOfRange(image, 8, 233), key);
        var rewriteDecision = store("customerVsamRewrite", "Success", rewrite);
        if (rewriteDecision.required("decision").asText().equals("Abend")) {
            writeStatus(image, rewriteDecision);
            return "LGV2";
        }
        return "";
    }

    private String addPolicy(byte[] image, PolicyArea policy, Connection database, String kind,
                             LocalDateTime time) throws Exception {
        var plan = store("policyInsertResult", "Success", "Success", kind, PilotFixture.BUFFER_LENGTH, false);
        writeStatus(image, plan);
        if (!plan.required("applyChanges").asBoolean()) {
            return "";
        }
        int id = 0;
        String status;
        try {
            id = insertKey(database,
                "INSERT INTO POLICY (CUSTOMERNUMBER, ISSUEDATE, EXPIRYDATE, POLICYTYPE, LASTCHANGED, BROKERID, BROKERSREFERENCE, PAYMENT) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", policy.customerNumber(),
                policy.get(28, 10), policy.get(38, 10), policy.layout.code, Timestamp.valueOf(time), policy.number(74, 10),
                policy.get(84, 10), policy.number(94, 6));
            status = "Success";
        } catch (SQLException failure) {
            status = "23506".equals(failure.getSQLState()) ? "ForeignKey" : "Error";
        }
        var parent = store("policyInsertResult", status, "Success", kind, PilotFixture.BUFFER_LENGTH, false);
        writeStatus(image, parent);
        if (!parent.required("applyChanges").asBoolean()) {
            return "";
        }
        PilotFixture.put(image, 18, 10, PilotFixture.digits(id, 10));
        policy.revision(time);
        Object[] values = policy.childFields();
        boolean endowment = policy.layout == PolicyArea.Layout.ENDOWMENT;
        boolean commercial = policy.layout == PolicyArea.Layout.COMMERCIAL;
        int leadingColumns = commercial ? 4 : 1;
        Object[] child = new Object[leadingColumns + values.length + (endowment ? 1 : 0)];
        child[0] = id;
        if (commercial) {
            child[1] = Timestamp.valueOf(time);
            child[2] = policy.get(28, 10);
            child[3] = policy.get(38, 10);
        }
        System.arraycopy(values, 0, child, leadingColumns, values.length);
        if (endowment) {
            // WS-VARY-LEN is a signed four-decimal-digit COMP receiver under TRUNC(STD).
            int paddingLength = (PilotFixture.BUFFER_LENGTH - policy.layout.end) % 10_000;
            child[child.length - 1] = policy.get(policy.layout.end, paddingLength);
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(child.length, "?"));
        status = update(database, "INSERT INTO " + policy.layout.table + " VALUES (" + placeholders + ")", child);
        if (!status.equals("Success")) {
            PilotFixture.put(image, 6, 2, "90");
            return "LGSQ";
        }
        status = update(database, "INSERT INTO KSDSPOLY VALUES (?, ?)", policy.key(), policy.record());
        writeStatus(image, store("policyVsamInsert", "Success", status));
        return "";
    }

    private void inquirePolicy(byte[] image, PolicyArea policy, Connection database, String kind) throws Exception {
        if (policy.layout == PolicyArea.Layout.COMMERCIAL) {
            inquireCommercial(image, policy, database);
            return;
        }
        try (var sql = database.prepareStatement(
                "SELECT * FROM GENAPP_" + policy.layout.table + " WHERE CUSTOMERNUMBER = ? AND POLICYNUMBER = ?")) {
            sql.setInt(1, policy.customerNumber());
            sql.setInt(2, policy.policyNumber());
            try (var rows = sql.executeQuery()) {
                boolean present = rows.next();
                var status = store("policyInquiryResult", present ? "Success" : "NoRow", "Success",
                                   kind, PilotFixture.BUFFER_LENGTH, false);
                writeStatus(image, status);
                if (status.required("applyChanges").asBoolean()) {
                    String padding = policy.layout == PolicyArea.Layout.ENDOWMENT ? rows.getString("PADDINGDATA") : "";
                    if (padding == null) {
                        padding = "";
                    }
                    if (policy.layout.end + padding.length() + 5 > PilotFixture.BUFFER_LENGTH) {
                        PilotFixture.put(image, 6, 2, "98");
                    } else {
                        policy.project(rows, padding, true);
                    }
                }
            }
        } catch (SQLException failure) {
            writeStatus(image, store("policyInquiryResult", "Error", "Success", kind, PilotFixture.BUFFER_LENGTH, false));
        }
    }

    private void inquireCommercial(byte[] image, PolicyArea policy, Connection database) throws Exception {
        String identifier = PilotFixture.read(image, 0, 6).toUpperCase(Locale.ROOT);
        boolean customerScan = identifier.equals("03ICOM");
        boolean postcodeScan = identifier.equals("05ICOM");
        boolean scan = customerScan || postcodeScan;
        String predicate = switch (identifier) {
            case "01ICOM" -> "CUSTOMERNUMBER = ? AND POLICYNUMBER = ?";
            case "02ICOM" -> "POLICYNUMBER = ?";
            case "03ICOM" -> "CUSTOMERNUMBER = ?";
            case "05ICOM" -> "ZIPCODE = ?";
            default -> throw new IllegalArgumentException("Unknown Commercial inquiry " + identifier);
        };
        String query = "SELECT * FROM GENAPP_COMMERCIAL WHERE " + predicate + " ORDER BY POLICYNUMBER";
        try (var sql = database.prepareStatement(query)) {
            switch (identifier) {
                case "01ICOM" -> {
                    sql.setInt(1, policy.customerNumber());
                    sql.setInt(2, policy.policyNumber());
                }
                case "02ICOM" -> sql.setInt(1, policy.policyNumber());
                case "03ICOM" -> sql.setInt(1, policy.customerNumber());
                case "05ICOM" -> sql.setString(1, policy.get(355, 8));
            }
            if (scan) {
                var request = PilotFixture.JSON.createObjectNode();
                request.putObject("commercialScan").put("customerScan", customerScan);
                int limit = scenarios.invoke("commercialScanLimit", request)
                    .required("commercialScan").required("maximumRows").asInt();
                sql.setMaxRows(limit);
            }
            try (var rows = sql.executeQuery()) {
                boolean found = rows.next();
                var decision = store("policyInquiryResult", found || scan ? "Success" : "NoRow", "Success",
                                     "Commercial", PilotFixture.BUFFER_LENGTH, false);
                writeStatus(image, decision);
                if (found && decision.required("applyChanges").asBoolean()) {
                    do {
                        PilotFixture.put(image, 8, 10, PilotFixture.digits(rows.getLong("CUSTOMERNUMBER"), 10));
                        PilotFixture.put(image, 18, 10, PilotFixture.digits(rows.getLong("POLICYNUMBER"), 10));
                        policy.project(rows, "", !scan);
                    } while (scan && rows.next());
                }
            }
        } catch (SQLException failure) {
            writeStatus(image, store("policyInquiryResult", "Error", "Success", "Commercial",
                                     PilotFixture.BUFFER_LENGTH, false));
        }
    }

    private String updatePolicy(byte[] image, PolicyArea policy, Connection database, String kind, LocalDateTime time) throws Exception {
        LocalDateTime revision = policyRevision(database, policy, true);
        boolean matching = revision != null && policy.revision().equals(PolicyArea.timestamp(revision));
        var plan = store("policyUpdatePlan", revision == null ? "NoRow" : "Success", "Success",
                         kind, PilotFixture.BUFFER_LENGTH, matching);
        writeStatus(image, plan);
        if (plan.required("applyChanges").asBoolean()) {
            var values = policy.childFields();
            var child = Arrays.copyOf(values, values.length + 1);
            child[values.length] = policy.policyNumber();
            String assignments = Arrays.stream(policy.layout.columns).map(column -> column.name() + "=?")
                .collect(java.util.stream.Collectors.joining(", "));
            String result = update(database,
                "UPDATE " + policy.layout.table + " SET " + assignments + " WHERE POLICYNUMBER=?", child);
            if (!result.equals("Success")) {
                return "";
            }
            update(database, "UPDATE POLICY SET ISSUEDATE=?, EXPIRYDATE=?, LASTCHANGED=?, BROKERID=?, BROKERSREFERENCE=? WHERE POLICYNUMBER=?",
                policy.get(28, 10), policy.get(38, 10), Timestamp.valueOf(time), policy.number(74, 10), policy.get(84, 10), policy.policyNumber());
            LocalDateTime persisted = policyRevision(database, policy, false);
            if (persisted == null) {
                database.rollback();
            } else {
                policy.revision(persisted);
            }
        }
        String vsam = update(database, "UPDATE KSDSPOLY SET RECORD_BYTES=? WHERE RECORD_KEY=?",
            policy.record(), policy.key());
        var status = store("policyVsamUpdate", vsam.equals("NoRow") ? vsam : "Success", vsam);
        writeStatus(image, status);
        if ("Abend".equals(status.required("decision").asText())) {
            return "NoRow".equals(vsam) ? "LGV3" : "LGV4";
        }
        return "";
    }

    private static LocalDateTime policyRevision(Connection database, PolicyArea policy, boolean lock)
        throws SQLException {
        String query = "SELECT LASTCHANGED FROM POLICY WHERE CUSTOMERNUMBER = ? AND POLICYNUMBER = ?";
        if (lock) {
            query += " FOR UPDATE";
        }
        try (var sql = database.prepareStatement(query)) {
            sql.setInt(1, policy.customerNumber());
            sql.setInt(2, policy.policyNumber());
            try (var rows = sql.executeQuery()) {
                return rows.next() ? rows.getObject(1, LocalDateTime.class) : null;
            }
        }
    }

    private void deletePolicy(byte[] image, PolicyArea policy, Connection database) throws Exception {
        String deleted = update(database, "DELETE FROM POLICY WHERE CUSTOMERNUMBER = ? AND POLICYNUMBER = ?",
                                policy.customerNumber(), policy.policyNumber());
        var status = store("policyDeleteResult", deleted.equals("NoRow") ? "Success" : deleted, "Success");
        writeStatus(image, status);
        if (status.required("applyChanges").asBoolean()) {
            String vsam = update(database, "DELETE FROM KSDSPOLY WHERE RECORD_KEY = ?", policy.key());
            writeStatus(image, store("policyVsamDelete", "Success", vsam));
        }
    }

    private static int insertKey(Connection database, String query, Object... values) throws SQLException {
        try (var sql = database.prepareStatement(query, Statement.RETURN_GENERATED_KEYS)) {
            for (int index = 0; index < values.length; index++) {
                sql.setObject(index + 1, values[index]);
            }
            sql.executeUpdate();
            try (var keys = sql.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("Identity key missing");
                }
                return keys.getInt(1);
            }
        }
    }

    private static String update(Connection database, String query, Object... values) {
        try (var sql = database.prepareStatement(query)) {
            for (int index = 0; index < values.length; index++) {
                sql.setObject(index + 1, values[index]);
            }
            return sql.executeUpdate() == 0 ? "NoRow" : "Success";
        } catch (SQLException failure) {
            return "Error";
        }
    }

    private void inquireCustomer(byte[] image, Connection database) throws Exception {
        long key = customerDbKey(image);
        String[] contact = null;
        String status;
        try (var sql = database.prepareStatement(
                "SELECT " + String.join(", ", CONTACT_COLUMNS) + " FROM CUSTOMER WHERE CUSTOMERNUMBER = ?")) {
            sql.setLong(1, key);
            try (var rows = sql.executeQuery()) {
                if (rows.next()) {
                    contact = new String[CONTACT_COLUMNS.length];
                    for (int field = 0; field < contact.length; field++) {
                        contact[field] = rows.getString(field + 1);
                        if (contact[field] == null) {
                            throw new SQLException("No indicator for nullable column", "22002");
                        }
                    }
                    status = "Success";
                } else {
                    status = "NoRow";
                }
            }
        } catch (SQLException failure) {
            status = "Error";
        }
        var result = store("customerInquiryResult", status, "Success");
        writeStatus(image, result);
        if (result.required("applyChanges").asBoolean()) {
            int offset = 18;
            for (int field = 0; field < contact.length; field++) {
                if (offset == 90) {
                    offset += 3;
                }
                PilotFixture.put(image, offset, CONTACT_WIDTHS[field], contact[field]);
                offset += CONTACT_WIDTHS[field];
            }
        }
    }

    private long customerDbKey(byte[] image) throws Exception {
        var keyRequest = PilotFixture.JSON.createObjectNode();
        keyRequest.putObject("customerInquiryKey")
            .put("displayCustomerNumber", Long.parseLong(PilotFixture.read(image, 8, 10)));
        return scenarios.invoke("decodeCustomerKey", keyRequest)
            .required("customerInquiryKey").required("dbCustomerNumber").longValue();
    }

    private static void writeStatus(byte[] image, JsonNode result) {
        int code = RETURN_CODES.get(result.required("returnCode").asText());
        PilotFixture.put(image, 6, 2, PilotFixture.digits(code, 2));
    }
}
