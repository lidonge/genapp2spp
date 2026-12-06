// SPDX-License-Identifier: EPL-2.0
package pilot.oracle;

import free.cobol2java.java.AccessStatusSink;
import free.cobol2java.java.ProgramControlService;

final class OracleEnvironment implements ProgramControlService {
    static int commareaLength;
    static String clock;

    static String formatRevision(String value) {
        return java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd-HH.mm.ss.SSSSSS")
            .format(java.sql.Timestamp.valueOf(value).toLocalDateTime());
    }

    static String sqlRevision(String display) {
        var format = java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd-HH.mm.ss.SSSSSS");
        return java.sql.Timestamp.valueOf(java.time.LocalDateTime.parse(display, format)).toString();
    }

    static free.cobol2java.java.SqlExecution policyInsertFailure(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && "23506".equals(sql.getSQLState())) {
                return free.cobol2java.java.SqlExecution.fromSourceCode(-530);
            }
        }
        return free.cobol2java.java.SqlExecution.fromFailure(failure);
    }

    static void abend(String code) {
        throw new IllegalStateException("CICS ABEND " + code);
    }

    static String asciiUpper(String value) {
        var result = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            result.append(c >= 'a' && c <= 'z' ? (char) (c - 'a' + 'A') : c);
        }
        return result.toString();
    }

    @Override
    public void returnToCaller(boolean save, AccessStatusSink status) {
        // Unwind a nested PERFORM as well as the entry paragraph.
        throw new ReturnToCaller();
    }

    @Override
    public boolean dispatchControlFlow(AccessStatusSink status) {
        throw new AssertionError("Return must unwind the entry");
    }

    @Override
    public void pushHandle() {
        throw new UnsupportedOperationException("GENAPP pilot does not use HANDLE");
    }

    @Override
    public void popHandle() {
        throw new UnsupportedOperationException("GENAPP pilot does not use HANDLE");
    }

    static final class ReturnToCaller extends RuntimeException {
        ReturnToCaller() {
            super(null, null, false, false);
        }
    }
}
