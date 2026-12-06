// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.servpp.sppframe.common.IServiceContainer;
import free.cobol2java.java.CicsCommandStatus;
import free.cobol2java.java.CicsTransactionService;
import free.cobol2java.java.IService;
import free.cobol2java.java.ProgramControlService;
import free.cobol2java.java.QueueAccessService;
import free.cobol2java.java.ResourceLockAccessService;
import free.cobol2java.java.ServiceManager;
import java.sql.Connection;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.managed.ManagedTransactionFactory;
import pilot.PilotFixture;
import pilot.PolicyMenuArea;
import pilot.oracle.models.Lgcmarea;

public final class OracleRunner {
    private static final Map<String, List<String>> RECORDS = Map.of(
        "lgicdb01", List.of("Customer"),
        "lgucdb01", List.of("Customer"),
        "lgacdb01", List.of("Customer", "SysibmSysdummy1"),
        "lgacdb02", List.of("CustomerSecure"),
        "lgdpdb01", List.of("Policy"),
        "lgapdb01", List.of("Policy", "Motor", "House", "Endowment", "Commercial", "SysibmSysdummy1"),
        "lgipdb01", List.of("GenappMotor", "GenappHouse", "GenappEndowment", "GenappCommercial"),
        "lgupdb01", List.of("Policy", "Motor", "House", "Endowment"));
    private static final Map<Class<?>, Class<?>> MAPPERS = new HashMap<>();
    private static final SqlSessionFactory SESSIONS = configure();

    private static SqlSessionFactory configure() {
        var transactions = new ManagedTransactionFactory();
        var properties = new Properties();
        properties.setProperty("closeConnection", "false");
        transactions.setProperties(properties);
        var datasource = new UnpooledDataSource("org.h2.Driver", PilotFixture.URL, null, null);
        var config = new Configuration(new Environment("genapp", transactions, datasource));
        RECORDS.forEach((unit, tables) -> {
            for (String table : tables) {
                String stem = "pilot.oracle.sql." + unit + "." + table;
                try {
                    Class<?> mapper = Class.forName(stem + "Mapper");
                    Class<?> repository = Class.forName(stem + "Repository");
                    config.addMapper(mapper);
                    MAPPERS.put(repository, mapper);
                } catch (ClassNotFoundException failure) {
                    throw new IllegalStateException("Missing generated SQL adapter " + stem, failure);
                }
            }
        });
        return new SqlSessionFactoryBuilder().build(config);
    }

    public static void main(String[] args) throws Exception {
        PilotFixture.serve((request, image, database, response) -> {
            OracleEnvironment.clock = request.path("clock").asText("2026-12-04T12:00:00.123456").replace('T', ' ');
            return run(request, image, database, response);
        });
    }

    private static String run(JsonNode request, byte[] image, Connection database, ObjectNode response) throws Exception {
        String program = request.required("program").asText();
        if (program.equals("LGWEBST5")) {
            return OracleMonitor.run(database);
        }
        if (program.equals("LGSTSQ")) {
            return OracleDiagnostic.run(request, image, database, response);
        }
        if (program.equals("LGSETUP")) {
            return OracleSetup.run(request, database, response);
        }
        if (program.equals("LGICVS01")) {
            return OracleVsamLookup.runCustomer(request, image, database, response);
        }
        if (program.equals("LGIPVS01")) {
            return OracleVsamLookup.runPolicy(request, image, database, response);
        }
        int length = request.required("length").intValue();
        var customerMenu = program.equals("LGTESTC1") ? new Lgtestc1() : null;
        var motorMenu = program.equals("LGTESTP1") ? new Lgtestp1() : null;
        var houseMenu = program.equals("LGTESTP3") ? new Lgtestp3() : null;
        var endowmentMenu = program.equals("LGTESTP2") ? new Lgtestp2() : null;
        var commercialMenu = program.equals("LGTESTP4") ? new Lgtestp4() : null;
        Lgcmarea area;
        if (customerMenu != null) {
            customerMenu.headless = new OracleCustomerMenu(request, response.putArray("menu"), database);
            area = customerMenu.workingArea();
        } else if (motorMenu != null) {
            motorMenu.headless = new OraclePolicyMenu(request, response.putArray("menu"), PolicyMenuArea.MOTOR);
            area = motorMenu.workingArea();
        } else if (houseMenu != null) {
            houseMenu.headless = new OraclePolicyMenu(request, response.putArray("menu"), PolicyMenuArea.HOUSE);
            area = houseMenu.workingArea();
        } else if (endowmentMenu != null) {
            endowmentMenu.headless = new OraclePolicyMenu(request, response.putArray("menu"), PolicyMenuArea.ENDOWMENT);
            area = endowmentMenu.workingArea();
        } else if (commercialMenu != null) {
            commercialMenu.headless = new OraclePolicyMenu(request, response.putArray("menu"), PolicyMenuArea.COMMERCIAL);
            area = commercialMenu.workingArea();
        } else {
            area = new Lgcmarea();
            area.caRequestId = PilotFixture.read(image, 0, 6);
            area.caReturnCode = Integer.parseInt(PilotFixture.read(image, 6, 2));
            area.caCustomerNum = Long.parseLong(PilotFixture.read(image, 8, 10));
            area.caRequestSpecific.$cobolBytes(Arrays.copyOfRange(image, 18, image.length));
        }
        OracleEnvironment.commareaLength = length;
        String abend = "";
        database.setAutoCommit(false);
        try (var sql = SESSIONS.openSession(database)) {
            var beans = repositories(sql);
            beans.put(ProgramControlService.class, new OracleEnvironment());
            beans.put(KsdscustRepository.class, new KsdscustRepository(database));
            beans.put(KsdspolyRepository.class, new KsdspolyRepository(database));
            if (customerMenu != null) {
                beans.put(QueueAccessService.class, customerMenu.headless);
                beans.put(ResourceLockAccessService.class, customerMenu.headless);
            }
            var statistics = new OracleStatistics(request, database);
            if (program.equals("LGASTAT1")) {
                beans.put(QueueAccessService.class, statistics);
            }
            beans.put(CicsTransactionService.class, new CicsTransactionService() {
                @Override
                public CicsCommandStatus rollback() {
                    try {
                        database.rollback();
                        return new CicsCommandStatus(0, 0);
                    } catch (java.sql.SQLException failure) {
                        throw new IllegalStateException("H2 SYNCPOINT ROLLBACK", failure);
                    }
                }
            });
            Map<String, IService> links = Map.ofEntries(
                Map.entry("LGICUS01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgicus01().procedure((Lgcmarea) value))),
                Map.entry("LGACUS01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgacus01().procedure((Lgcmarea) value))),
                Map.entry("LGUCUS01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgucus01().procedure((Lgcmarea) value))),
                Map.entry("LGIPOL01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgipol01().procedure((Lgcmarea) value))),
                Map.entry("LGAPOL01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgapol01().procedure((Lgcmarea) value))),
                Map.entry("LGDPOL01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgdpol01().procedure((Lgcmarea) value))),
                Map.entry("LGUPOL01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgupol01().procedure((Lgcmarea) value))),
                Map.entry("LGICDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgicdb01().procedure((Lgcmarea) value))),
                Map.entry("LGACDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgacdb01().procedure((Lgcmarea) value))),
                Map.entry("LGACDB02", link(PilotFixture.BUFFER_LENGTH, value -> security((Lgacdb01.Cdb2area) value))),
                Map.entry("LGACVS01", link(225, value -> new Lgacvs01().procedure((Lgcmarea) value))),
                Map.entry("LGUCDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgucdb01().procedure((Lgcmarea) value))),
                Map.entry("LGUCVS01", link(225, value -> new Lgucvs01().procedure((Lgcmarea) value))),
                Map.entry("LGDPDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgdpdb01().procedure((Lgcmarea) value))),
                Map.entry("LGDPVS01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgdpvs01().procedure((Lgcmarea) value))),
                Map.entry("LGAPDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgapdb01().procedure((Lgcmarea) value))),
                Map.entry("LGAPVS01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgapvs01().procedure((Lgcmarea) value))),
                Map.entry("LGIPDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgipdb01().procedure((Lgcmarea) value, null))),
                Map.entry("LGUPDB01", link(PilotFixture.BUFFER_LENGTH, value -> new Lgupdb01().procedure((Lgcmarea) value))),
                Map.entry("LGUPVS01", link(225, value -> new Lgupvs01().procedure((Lgcmarea) value))),
                Map.entry("LGSTSQ", link(90, new OracleDiagnostic(request, database, true)::fromLink))
            );
            ServiceManager.setServiceContainer(new IServiceContainer() {
                @Override
                public <T> T getService(Class<T> type) {
                    return type.cast(beans.get(type));
                }

                @Override
                public Object getService(String name) {
                    return links.get(name.stripTrailing());
                }

                @Override
                public String getServiceName(Class<?> type) {
                    return type.getSimpleName();
                }
            });
            try {
                switch (program) {
                    case "LGASTAT1" -> {
                        var stats = new Lgastat1();
                        stats.statistics = statistics;
                        stats.procedure(area);
                    }
                    case "LGTESTC1" -> customerMenu.procedure(null, null);
                    case "LGTESTP1" -> motorMenu.procedure(null, null);
                    case "LGTESTP3" -> houseMenu.procedure(null, null);
                    case "LGTESTP2" -> endowmentMenu.procedure(null, null);
                    case "LGTESTP4" -> commercialMenu.procedure(null, null);
                    case "LGICUS01" -> new Lgicus01().procedure(area);
                    case "LGACUS01" -> new Lgacus01().procedure(area);
                    case "LGUCUS01" -> new Lgucus01().procedure(area);
                    case "LGUCDB01" -> new Lgucdb01().procedure(area);
                    case "LGUCVS01" -> new Lgucvs01().procedure(area);
                    case "LGAPOL01" -> new Lgapol01().procedure(area);
                    case "LGIPOL01" -> new Lgipol01().procedure(area);
                    case "LGUPOL01" -> new Lgupol01().procedure(area);
                    case "LGDPOL01" -> new Lgdpol01().procedure(area);
                    default -> throw new IllegalArgumentException("Unsupported oracle program " + program);
                }
            } catch (OracleEnvironment.ReturnToCaller done) {
                // Top-level CICS RETURN is ordinary completion.
            } catch (IllegalStateException failure) {
                String message = failure.getMessage();
                if (message == null || !message.matches("CICS ABEND [A-Z0-9]{4}")) {
                    throw failure;
                }
                abend = message.substring("CICS ABEND ".length());
            } finally {
                ServiceManager.clearServiceContainer();
            }
            if (abend.isEmpty()) {
                database.commit();
            } else {
                database.rollback();
            }
        }
        if (length > 0 || customerMenu != null || motorMenu != null || houseMenu != null || endowmentMenu != null || commercialMenu != null) {
            PilotFixture.put(image, 0, 6, area.caRequestId);
            PilotFixture.put(image, 6, 2, PilotFixture.digits(area.caReturnCode, 2));
            PilotFixture.put(image, 8, 10, PilotFixture.digits(area.caCustomerNum, 10));
            System.arraycopy(area.caRequestSpecific.$cobolBytes(), 0, image, 18, image.length - 18);
        }
        return abend;
    }

    private static Map<Class<?>, Object> repositories(SqlSession session) throws ReflectiveOperationException {
        Map<Class<?>, Object> beans = new HashMap<>();
        for (var entry : MAPPERS.entrySet()) {
            var repository = entry.getKey();
            var mapper = entry.getValue();
            beans.put(repository, repository.getConstructor(mapper).newInstance(session.getMapper(mapper)));
        }
        return beans;
    }

    private static IService link(int length, Consumer<Object> program) {
        return new IService() {
            @Override
            public Object invoke(Object... args) {
                int callerLength = OracleEnvironment.commareaLength;
                OracleEnvironment.commareaLength = length;
                try {
                    program.accept(args[0]);
                } catch (OracleEnvironment.ReturnToCaller done) {
                    // Unwind only the linked CICS program.
                } finally {
                    OracleEnvironment.commareaLength = callerLength;
                }
                return null;
            }
        };
    }

    private static void security(Lgacdb01.Cdb2area request) {
        // Java emits different owner classes for the two declarations of the same CICS linkage.
        var area = new Lgacdb02.Dfhcommarea();
        area.d2RequestId = request.d2RequestId;
        area.d2CustomerNum = request.d2CustomerNum;
        area.d2CustsecrPass = request.d2CustsecrPass;
        area.d2CustsecrCount = request.d2CustsecrCount;
        area.d2CustsecrState = request.d2CustsecrState;
        new Lgacdb02().procedure(area);
    }
}
