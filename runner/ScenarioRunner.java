// Based on the public IBM CICS GENAPP interface.
// SPDX-License-Identifier: EPL-2.0
package pilot.spp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.servpp.service.jdbc.DriverManagerJdbcDataSource;
import com.servpp.service.runtime.GeneratedApplicationDeployment;
import com.servpp.service.runtime.LocalGeneratedServiceRuntime;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

public final class ScenarioRunner {
    private static final Set<String> SCENARIOS = Set.of(
        "addCustomer", "inquireCustomer", "addPolicy", "inquirePolicy", "updatePolicy", "deletePolicy",
        "decodeCustomerKey", "customerInquiryResult", "customerInsertResult", "securityInsertResult",
        "updateCustomer", "customerDbUpdateEntry", "customerUpdateResult", "customerVsamRead", "customerVsamRewrite",
        "customerVsamResult", "policyInsertResult", "policyInquiryResult", "policyUpdatePlan",
        "policyDeleteResult", "policyVsamInsert", "policyVsamUpdate", "policyVsamDelete",
        "chooseCustomerAction", "finishCustomerAction", "choosePolicyAction", "finishPolicyAction", "finishHousePolicyAction", "finishEndowmentPolicyAction",
        "chooseCommercialPolicyAction", "finishCommercialPolicyAction", "selectCommercialInquiry", "commercialScanLimit", "countTransaction", "chooseCustomerRange", "finishCustomerKey", "resolvePolicyKey", "setupGenapp", "writeDiagnostic", "measureMonitorDelta", "accumulateMonitorCount");

    private final ObjectMapper mapper = new ObjectMapper();
    private final LocalGeneratedServiceRuntime runtime;

    ScenarioRunner() {
        var datasource = new DriverManagerJdbcDataSource(
            "org.h2.Driver", "jdbc:h2:mem:genapp;DB_CLOSE_DELAY=-1", null, null);
        runtime = LocalGeneratedServiceRuntime.jsonSnapshots(datasource, mapper, ignored -> null);
        GeneratedApplicationDeployment.install(runtime, "genappApplication");
    }

    JsonNode invoke(String scenario, JsonNode facts) throws Exception {
        if (!SCENARIOS.contains(scenario)) {
            throw new IllegalArgumentException("Unknown scenario " + scenario);
        }
        String className = scenario.substring(0, 1).toUpperCase(Locale.ROOT) + scenario.substring(1);
        var type = Class.forName("pilot.spp.genapp.model." + className + "Request");
        Object request = mapper.treeToValue(facts, type);
        runtime.executeGeneratedService("genapp." + scenario, request);
        return mapper.valueToTree(request);
    }

    public static void main(String[] args) throws Exception {
        var runner = new ScenarioRunner();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null; ) {
                var envelope = runner.mapper.readTree(line);
                var result = runner.invoke(envelope.required("scenario").asText(), envelope.required("request"));
                System.out.println("@RESULT " + runner.mapper.writeValueAsString(result));
            }
        }
    }
}
