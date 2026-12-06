// Based on IBM CICS GENAPP. Copyright IBM Corp. 2011, 2020.
// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import free.cobol2java.java.ServiceManager;
import free.cobol2java.java.QueueAccessService;
import free.cobol2java.java.ResourceLockAccessService;
import free.cobol2java.java.ProgramControlService;
import com.servpp.sppframe.common.IServiceContainer;
import java.sql.Connection;
import java.util.Map;
import pilot.LookupHarness;
import pilot.PilotFixture;

final class OracleVsamLookup {
    private final JsonNode request;

    OracleVsamLookup(JsonNode request) {
        this.request = request;
    }

    String invokingProgram() {
        return PilotFixture.fixed(request.path("invokingProgram").asText(""), 8);
    }

    String startCode() {
        return PilotFixture.fixed(request.path("startCode").asText(""), 2);
    }

    double sample() {
        return LookupHarness.fraction(request) / 10000.0;
    }

    static String runCustomer(JsonNode request, byte[] image, Connection database, ObjectNode reply) {
        var control = new OracleCustomerMenu(request, null, database);
        Map<Class<?>, Object> services = Map.of(QueueAccessService.class, control,
            ResourceLockAccessService.class, control, ProgramControlService.class, new OracleEnvironment(),
            KsdscustRepository.class, new KsdscustRepository(database));
        OracleEnvironment.commareaLength = request.required("length").intValue();
        install(services);
        var program = new Lgicvs01();
        program.lookup = new OracleVsamLookup(request);
        var area = new Lgicvs01.Dfhcommarea();
        try {
            program.procedure(area);
        } catch (OracleEnvironment.ReturnToCaller done) {
            // Normal RETURN at the linked or terminal boundary.
        } finally {
            ServiceManager.clearServiceContainer();
        }
        if (LookupHarness.linked(request)) {
            PilotFixture.put(image, 0, 84, area.commaData.commaDataH + PilotFixture.digits(area.commaData.commaDataHigh, 10));
        } else {
            reply.put("lookup", program.response());
        }
        return "";
    }

    String terminalKey() {
        return request.required("partialPolicyKey").asText();
    }

    static String runPolicy(JsonNode request, byte[] image, Connection database, ObjectNode reply) {
        var services = Map.of(KsdspolyRepository.class, new KsdspolyRepository(database),
                              ProgramControlService.class, new OracleEnvironment());
        install(services);
        OracleEnvironment.commareaLength = request.required("length").intValue();
        var program = new Lgipvs01();
        program.lookup = new OracleVsamLookup(request);
        var area = new Lgipvs01.Dfhcommarea();
        area.commaData.commaDataText = PilotFixture.read(image, 0, 11);
        area.commaData.commaDataKey = PilotFixture.read(image, 11, 21);
        try {
            program.procedure(area);
        } catch (OracleEnvironment.ReturnToCaller done) {
            // Normal RETURN at the linked or terminal boundary.
        } finally {
            ServiceManager.clearServiceContainer();
        }
        if (LookupHarness.linked(request)) {
            PilotFixture.put(image, 0, 90, area.commaData.commaDataText + area.commaData.commaDataKey);
        } else {
            reply.put("lookup", program.response());
        }
        return "";
    }

    private static void install(Map<? extends Class<?>, ?> services) {
        ServiceManager.setServiceContainer(new IServiceContainer() {
            @Override public <T> T getService(Class<T> type) { return type.cast(services.get(type)); }
            @Override public Object getService(String name) { return null; }
            @Override public String getServiceName(Class<?> type) { return type.getSimpleName(); }
        });
    }
}
